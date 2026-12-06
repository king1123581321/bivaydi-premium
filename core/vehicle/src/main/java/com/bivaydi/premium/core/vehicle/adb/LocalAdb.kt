package com.bivaydi.premium.core.vehicle.adb

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import com.bivaydi.premium.core.vehicle.data.RuntimeShellExecutor
import com.bivaydi.premium.core.vehicle.data.ShellExecutor
import com.bivaydi.premium.core.vehicle.memory.ShellParsers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Yerel ADB bağlantı durumu. */
sealed interface AdbStatus {
    data class Disconnected(val reason: String? = null) : AdbStatus
    object Connecting : AdbStatus
    /** Açık anahtar gönderildi; araç ekranındaki pencerede "Her zaman izin ver" + İzin ver bekleniyor. */
    data class AwaitingApproval(val fingerprint: String) : AdbStatus
    /** Daha önce onaylanan anahtar artık tanınmıyor (yetkiler iptal edilmiş); "Bağlan" ile yeniden onay. */
    object NeedsApproval : AdbStatus
    data class Connected(val uid: Int?, val port: Int, val device: String) : AdbStatus

    val label: String
        get() = when (this) {
            is Disconnected -> "Bağlı değil" + (reason?.let { " · $it" } ?: "")
            Connecting -> "Bağlanıyor…"
            is AwaitingApproval -> "İzin bekleniyor (araç ekranında onaylayın)"
            NeedsApproval -> "Yeniden onay gerekli"
            is Connected -> "Bağlı" + (uid?.let { " · uid=$it" } ?: "")
        }
}

data class AdbLogEntry(val atMs: Long, val command: String, val ok: Boolean, val summary: String)

/**
 * Uygulama içi yerel ADB istemcisi: aracın kendi adbd'sine 127.0.0.1 üzerinden (klasik TCP ADB, `adb tcpip` /
 * Geliştirici seçenekleri → "Ağ üzerinden ADB") bağlanır ve UID 2000 kabuğu alır. Bugjaeger vb. gerekmez.
 *
 *  - Yalnız [AdbCommandPolicy] beyaz listesindeki komutlar çalışır; diğerleri cihaza HİÇ gönderilmez.
 *  - Araca yazma (CAN, `service call autoservice`, setprop…) beyaz listede yoktur ve eklenmez (CLAUDE.md).
 *  - RSA anahtarı uygulamanın özel dizininde (`files/adb/adbkey`) kalır. İlk bağlantıda araç ekranında sistem
 *    penceresi çıkar; "Bu bilgisayara her zaman izin ver" işaretlenirse sonraki açılışlarda sessizce bağlanır.
 *  - Android 11+ "Kablosuz hata ayıklama" (eşleştirme kodu + TLS) DESTEKLENMEZ (bkz. [AdbTlsRequiredException]).
 */
class LocalAdb private constructor(private val app: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = ReentrantLock()
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val keyDir = File(app.filesDir, "adb")
    private val propShell: ShellExecutor = RuntimeShellExecutor()

    @Volatile private var connection: AdbConnection? = null
    private var connectJob: Job? = null

    val policy = AdbCommandPolicy(
        ownPackage = app.packageName,
        ownPid = { android.os.Process.myPid() },
        dynamicProtected = { protectedNow() },
    )

    private val _status = MutableStateFlow<AdbStatus>(AdbStatus.Disconnected())
    val status: StateFlow<AdbStatus> = _status.asStateFlow()

    private val _log = MutableStateFlow<List<AdbLogEntry>>(emptyList())
    /** Son komutlar (en yeni başta, en çok [LOG_SIZE]). Yalnız komut + kısa özet; cihaz dışına gönderilmez. */
    val log: StateFlow<List<AdbLogEntry>> = _log.asStateFlow()

    val isConnected: Boolean get() = _status.value is AdbStatus.Connected && connection?.isOpen == true

    /** Bir kez onaylanmış (en az bir başarılı bağlantı) mı? Otomatik yeniden bağlanma buna bakar. */
    val wasAuthorized: Boolean get() = prefs.getBoolean(KEY_AUTHORIZED, false)

    /** Uygulama açılışında: daha önce onaylandıysa sessizce (pencere açmadan) bağlan. */
    fun autoConnect() {
        if (wasAuthorized && !isConnected) connect(interactive = false)
    }

    /** Arka planda bağlanır. [interactive] true ise gerekirse araç ekranında izin penceresi açılır. */
    fun connect(interactive: Boolean = true): Job {
        connectJob?.takeIf { it.isActive }?.let { return it }
        return scope.launch { connectBlocking(interactive) }.also { connectJob = it }
    }

    /**
     * Engelleyen, sessiz (pencere açmayan) bağlantı güvencesi: bağlıysa true; daha önce onaylandıysa en çok
     * 30 sn'de bir sessizce yeniden bağlanmayı dener. Yalnız arka plan iş parçacığında çağrılmalı.
     */
    fun ensureConnectedBlocking(): Boolean {
        if (isConnected) return true
        if (!wasAuthorized) return false
        val now = System.currentTimeMillis()
        if (now - lastSilentAttemptMs < SILENT_RETRY_MS) return false
        lastSilentAttemptMs = now
        if (!lock.tryLock()) return false // başka bağlantı/komut sürüyor; bekletme
        return try { connectLocked(interactive = false) } finally { lock.unlock() }
    }

    @Volatile private var lastSilentAttemptMs = 0L

    suspend fun connectNow(interactive: Boolean = true): Boolean = withContext(Dispatchers.IO) { connectBlocking(interactive) }

    fun disconnect() {
        lock.withLock {
            connection?.close()
            connection = null
        }
        _status.value = AdbStatus.Disconnected("kapatıldı")
    }

    /** Anahtarı siler; araçtaki eski onay "USB hata ayıklama yetkilerini iptal et" ile temizlenebilir. */
    fun resetKey() {
        disconnect()
        lock.withLock {
            File(keyDir, KEY_FILE).delete()
            prefs.edit().putBoolean(KEY_AUTHORIZED, false).apply()
        }
        _status.value = AdbStatus.Disconnected("anahtar sıfırlandı")
        addLog("anahtar sıfırlandı", true, "Yeni anahtar bir sonraki bağlantıda üretilir")
    }

    fun fingerprint(): String? = runCatching { loadOrCreateKey().fingerprint() }.getOrNull()

    /** Beyaz listedeki komutu çalıştırır (IO'da). Bağlı değilse önce sessizce bağlanmayı dener. */
    suspend fun shell(command: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): Result<String> =
        withContext(Dispatchers.IO) { shellBlocking(command, timeoutMs) }

    /** [shell]'in engelleyen hâli (yalnız arka plan iş parçacığında çağrılmalı; ör. PrivilegedShell). */
    fun shellBlocking(command: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): Result<String> {
        val verdict = policy.check(command)
        if (verdict is AdbCommandPolicy.Verdict.Rejected) {
            addLog(command, false, "Reddedildi: ${verdict.reason}")
            return Result.failure(SecurityException("Beyaz listede olmayan komut (${verdict.reason})"))
        }
        val r = lock.withLock {
            runCatching { execLocked(command, timeoutMs) }.recoverCatching { e ->
                if (e is AdbStaleConnectionException) {
                    // Komut hiç çalışmadı: sessizce yeniden bağlanıp bir kez daha dene.
                    dropLocked(null)
                    execLocked(command, timeoutMs)
                } else throw e
            }
        }
        r.onSuccess { addLog(command, true, it.trim().take(200).ifEmpty { "(çıktı yok)" }) }
            .onFailure { addLog(command, false, it.message ?: it.javaClass.simpleName) }
        return r
    }

    // ------------------------------------------------------------------ iç

    private fun execLocked(command: String, timeoutMs: Long): String {
        val c = connection?.takeIf { it.isOpen } ?: run {
            if (!wasAuthorized || !connectLocked(interactive = false)) throw IllegalStateException("ADB bağlı değil")
            connection ?: throw IllegalStateException("ADB bağlı değil")
        }
        return try {
            c.exec(command, timeoutMs)
        } catch (e: AdbStaleConnectionException) {
            throw e
        } catch (e: java.io.IOException) {
            if (!c.isOpen) dropLocked(e.message)
            throw e
        }
    }

    private fun dropLocked(reason: String?) {
        connection?.close()
        connection = null
        _status.value = AdbStatus.Disconnected(reason)
    }

    private fun connectBlocking(interactive: Boolean): Boolean = lock.withLock { connectLocked(interactive) }

    private fun connectLocked(interactive: Boolean): Boolean {
        connection?.takeIf { it.isOpen }?.let { if (_status.value is AdbStatus.Connected) return true }
        _status.value = AdbStatus.Connecting
        val key = try {
            loadOrCreateKey()
        } catch (e: Exception) {
            _status.value = AdbStatus.Disconnected("anahtar üretilemedi")
            return false
        }
        var lastError: String? = null
        for (port in candidatePorts()) {
            try {
                val hs = AdbConnection.connect(
                    HOST, port, key, allowPublicKey = interactive,
                    onAwaitingApproval = { _status.value = AdbStatus.AwaitingApproval(key.fingerprint()) },
                )
                when (hs) {
                    is AdbConnection.Handshake.Connected -> {
                        val c = hs.connection
                        connection = c
                        prefs.edit().putBoolean(KEY_AUTHORIZED, true).putInt(KEY_PORT, port).apply()
                        val uid = runCatching { ShellParsers.uid(c.exec("id -u", 3_000)) }.getOrNull()
                        if (!c.isOpen) { connection = null; lastError = "bağlantı koptu"; continue }
                        _status.value = AdbStatus.Connected(uid, port, deviceName(c.banner))
                        addLog("bağlan 127.0.0.1:$port", true, "uid=${uid ?: "?"}")
                        return true
                    }
                    AdbConnection.Handshake.NeedsApproval -> {
                        _status.value = AdbStatus.NeedsApproval
                        return false
                    }
                }
            } catch (e: AdbTlsRequiredException) {
                lastError = "port $port TLS istiyor"
            } catch (e: AdbApprovalTimeoutException) {
                _status.value = AdbStatus.Disconnected("onay gelmedi")
                addLog("bağlan 127.0.0.1:$port", false, e.message ?: "onay gelmedi")
                return false
            } catch (e: java.net.ConnectException) {
                lastError = "port $port kapalı"
            } catch (e: Exception) {
                lastError = e.message ?: e.javaClass.simpleName
            }
        }
        val reason = lastError ?: "ADB portu bulunamadı"
        _status.value = AdbStatus.Disconnected(reason)
        if (interactive) addLog("bağlan", false, reason)
        return false
    }

    /** Önce son başarılı port, sonra `service.adb.tcp.port` / `persist.adb.tcp.port`, sonra 5555. */
    private fun candidatePorts(): List<Int> {
        val out = LinkedHashSet<Int>()
        prefs.getInt(KEY_PORT, 0).takeIf { it in 1..65535 }?.let { out += it }
        for (prop in listOf("service.adb.tcp.port", "persist.adb.tcp.port")) {
            // getprop okuma herkese açıktır (yazma yok).
            propShell.run("getprop $prop", 1_000)?.trim()?.toIntOrNull()?.takeIf { it in 1..65535 }?.let { out += it }
        }
        out += DEFAULT_PORT
        return out.toList()
    }

    @Synchronized
    private fun loadOrCreateKey(): AdbKey {
        val f = File(keyDir, KEY_FILE)
        if (f.isFile) AdbKey.fromPkcs8Pem(f.readText())?.let { return it }
        keyDir.mkdirs()
        val k = AdbKey.generate()
        val tmp = File(keyDir, "$KEY_FILE.tmp")
        tmp.writeText(k.toPkcs8Pem())
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        prefs.edit().putBoolean(KEY_AUTHORIZED, false).apply()
        return k
    }

    /** Varsayılan başlatıcı ve etkin klavyeler (am kill ile asla kapatılmaz). */
    private fun protectedNow(): Set<String> {
        val out = HashSet<String>()
        out += app.packageName
        runCatching {
            app.getSystemService(InputMethodManager::class.java)?.enabledInputMethodList?.forEach { out += it.packageName }
        }
        runCatching {
            Settings.Secure.getString(app.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')
                ?.takeIf { it.isNotBlank() }?.let { out += it }
        }
        runCatching {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            app.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName?.let { out += it }
        }
        return out
    }

    private fun addLog(command: String, ok: Boolean, summary: String) {
        val e = AdbLogEntry(System.currentTimeMillis(), command, ok, summary.replace('\n', ' '))
        _log.update { (listOf(e) + it).take(LOG_SIZE) }
    }

    private fun deviceName(banner: String): String =
        Regex("""ro\.product\.model=([^;]+)""").find(banner)?.groupValues?.get(1)
            ?: banner.substringBefore("::").ifBlank { "cihaz" }

    companion object {
        const val HOST = "127.0.0.1"
        const val DEFAULT_PORT = 5555
        const val DEFAULT_TIMEOUT_MS = 10_000L
        private const val LOG_SIZE = 12
        private const val SILENT_RETRY_MS = 30_000L
        private const val PREFS = "local_adb"
        private const val KEY_AUTHORIZED = "authorized"
        private const val KEY_PORT = "port"
        private const val KEY_FILE = "adbkey"

        @Volatile private var instance: LocalAdb? = null

        fun get(ctx: Context): LocalAdb =
            instance ?: synchronized(this) { instance ?: LocalAdb(ctx.applicationContext).also { instance = it } }

        /** Henüz oluşturulmadıysa null (ör. saf testlerde). */
        fun peek(): LocalAdb? = instance
    }
}
