package com.bivaydi.premium

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Uygulama içi güncelleme. Sahibinin Oracle sunucusundaki `latest.json`a bakar; daha yeni sürüm varsa
 * kullanıcı "Güncelle"ye basınca indirir, SHA-256'yı doğrular ve Android'in kendi kurulum penceresini açar.
 * Sessiz kurulum YOK: her güncellemeyi kullanıcı sistem penceresinde onaylar; Android ayrıca aynı imzayı şart koşar.
 */
class AppUpdater(private val context: Context) {

    sealed interface State {
        data object Off : State
        data object UpToDate : State
        data class Available(val versionName: String, val versionCode: Int, val notes: String) : State
        data class Downloading(val percent: Int) : State
        data object NeedsPermission : State
        data object Installing : State
        data class Failed(val message: String) : State
    }

    private data class Release(val versionCode: Int, val versionName: String, val url: String, val sha256: String, val size: Long, val notes: String)

    private val base = BuildConfig.UPDATE_URL.trim()
    private val _state = MutableStateFlow<State>(if (base.isEmpty()) State.Off else State.UpToDate)
    val state: StateFlow<State> = _state.asStateFlow()
    private var latest: Release? = null

    /** Sunucuyu yoklar (arka planda çağrılmalı). */
    suspend fun check() = withContext(Dispatchers.IO) {
        if (base.isEmpty()) return@withContext
        if (_state.value is State.Downloading || _state.value is State.Installing) return@withContext
        runCatching {
            val j = JSONObject(httpText(base + "latest.json"))
            val r = Release(
                j.getInt("versionCode"), j.getString("versionName"), j.getString("url"),
                j.getString("sha256").lowercase(), j.optLong("size", 0), j.optString("notes"),
            )
            latest = r
            _state.value = if (r.versionCode > BuildConfig.VERSION_CODE) State.Available(r.versionName, r.versionCode, r.notes) else State.UpToDate
        }.onFailure { Log.i(TAG, "güncelleme denetimi başarısız: ${it.message}") }
    }

    /** İndirir, doğrular ve kurulum penceresini açar. */
    suspend fun downloadAndInstall() = withContext(Dispatchers.IO) {
        val r = latest ?: return@withContext
        if (!context.packageManager.canRequestPackageInstalls()) {
            _state.value = State.NeedsPermission
            withContext(Dispatchers.Main) {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
            return@withContext
        }
        runCatching {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val file = File(dir, "bivaydi-${r.versionCode}.apk")
            download(base + r.url, file, r.size)
            val sha = sha256(file)
            check(sha == r.sha256) { "Dosya doğrulanamadı (SHA-256 uyuşmuyor)" }
            _state.value = State.Installing
            install(file)
        }.onFailure { _state.value = State.Failed(it.message ?: "indirme hatası") }
    }

    private fun download(url: String, out: File, expected: Long) {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 30_000
        try {
            check(c.responseCode == 200) { "Sunucu yanıtı ${c.responseCode}" }
            val total = if (expected > 0) expected else c.contentLengthLong
            var done = 0L
            c.inputStream.use { input ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        o.write(buf, 0, n); done += n
                        if (total > 0) _state.value = State.Downloading((done * 100 / total).toInt().coerceIn(0, 100))
                    }
                }
            }
        } finally { c.disconnect() }
    }

    private fun install(apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            .apply { setAppPackageName(context.packageName) }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("bivaydi.apk", 0, apk.length()).use { o -> apk.inputStream().use { it.copyTo(o) }; session.fsync(o) }
            val action = "${context.packageName}.INSTALL_STATUS"
            context.applicationContext.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                        PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                            @Suppress("DEPRECATION")
                            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                            confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { runCatching { ctx.startActivity(it) } }
                        }
                        PackageInstaller.STATUS_SUCCESS -> runCatching { ctx.unregisterReceiver(this) }
                        else -> {
                            _state.value = State.Failed(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "kurulum iptal/başarısız")
                            runCatching { ctx.unregisterReceiver(this) }
                        }
                    }
                }
            }, IntentFilter(action))
            val pi = PendingIntent.getBroadcast(
                context, id, Intent(action).setPackage(context.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(pi.intentSender)
        }
    }

    private fun httpText(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000; c.readTimeout = 8_000
        try {
            check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { ins -> val b = ByteArray(64 * 1024); while (true) { val n = ins.read(b); if (n < 0) break; md.update(b, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object { private const val TAG = "BivaydiUpdate" }
}
