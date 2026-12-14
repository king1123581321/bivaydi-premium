package com.bivaydi.premium.core.vehicle.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * `android.hardware.bydauto.*` sınıflarına YANSIMA ile erişimin tek noktası (okuma kaynağı + klima arka ucu paylaşır).
 *
 * - Derleme bağımlılığı / BYD stub'ı YOK; BYD kodu depoya kopyalanmaz.
 * - Sınıf arama sırası: (1) çerçeve (boot classpath; DiLink 3 / DiLink 100), (2) BYD'nin kendi SİSTEM paketleri
 *   (DiLink 5'te sınıflar çerçevede değil, ör. `com.byd.data.collect` içinde — byd-trip-stats; Shark 6'da
 *   `com.byd.hvac` — SharkHub). Yalnız `FLAG_SYSTEM` bayraklı paketten yüklenir.
 * - Her `invoke` önce [BydAutoMethodPolicy.check]'ten geçer: okuma getter'ları + yalnız klima konfor yazmaları.
 *   Sürüş dinamiği / ham kanal yöntemleri hiçbir yoldan çağrılamaz.
 * - İzin denetimi atlatılmaz: `getInstance`'a uygulamanın kendi bağlamı verilir (izinleri yoksa SecurityException
 *   tanılamada görünür). Topluluktaki "izin denetimini yutan ContextWrapper" yöntemi bilinçli olarak KULLANILMAZ.
 */
class BydAutoReflect private constructor(context: Context) {
    private val app = context.applicationContext

    @Volatile var loader: ClassLoader? = null
        private set
    @Volatile var classSource: String? = null
        private set
    @Volatile private var resolved = false

    private val classes = HashMap<BydAutoDevice, Class<*>>()
    private val instances = HashMap<BydAutoDevice, Any>()
    private val instanceErrors = HashMap<BydAutoDevice, String>()
    private val constCache = HashMap<BydAutoDevice, Map<String, Int>>()
    private val lock = Any()

    /** Komut/okuma çağrısının sonucu. */
    sealed interface Call {
        data class Ok(val value: Any?) : Call
        data class Fail(val security: Boolean, val rejected: Boolean, val detail: String) : Call
    }

    // ------------------------------------------------------------------ sınıf yükleme

    /** Sınıf yükleyiciyi bir kez bulur. Bulunamazsa sınıf kaynağı null kalır (sessizce "yok"). */
    fun resolve(): ClassLoader? = synchronized(lock) {
        if (resolved) return loader
        resolved = true
        val probeClass = BydAutoDevice.entries.map { it.className }
        // (1) Çerçeve
        val own = app.classLoader
        if (probeClass.any { loadOrNull(own, it) != null }) {
            loader = own
            classSource = "çerçeve (boot classpath)"
            return own
        }
        // (2) BYD sistem paketleri
        for (pkg in CANDIDATE_PACKAGES) {
            val info: ApplicationInfo = try {
                app.packageManager.getApplicationInfo(pkg, 0)
            } catch (_: Throwable) { continue }
            if (info.flags and ApplicationInfo.FLAG_SYSTEM == 0) continue // yalnız sistem uygulaması
            val cl = try {
                app.createPackageContext(pkg, Context.CONTEXT_INCLUDE_CODE or Context.CONTEXT_IGNORE_SECURITY).classLoader
            } catch (_: Throwable) { null } ?: continue
            if (probeClass.any { loadOrNull(cl, it) != null }) {
                loader = cl
                classSource = "paket: $pkg"
                return cl
            }
        }
        null
    }

    /** Yeniden tarama (izin verildikten sonra): örnekler ve hatalar sıfırlanır. */
    fun reset() = synchronized(lock) {
        resolved = false
        loader = null
        classSource = null
        classes.clear()
        instances.clear()
        instanceErrors.clear()
        constCache.clear()
    }

    private fun loadOrNull(cl: ClassLoader, name: String): Class<*>? = try {
        Class.forName(name, false, cl)
    } catch (_: Throwable) { null }

    fun classOf(d: BydAutoDevice): Class<*>? = synchronized(lock) {
        classes[d]?.let { return it }
        val cl = resolve() ?: return null
        val c = loadOrNull(cl, d.className) ?: return null
        classes[d] = c
        c
    }

    /** Sınıfın `public static final int` sabitleri (değer kodlamaları için). */
    fun constants(d: BydAutoDevice): Map<String, Int> = synchronized(lock) {
        constCache[d]?.let { return it }
        val c = classOf(d) ?: return emptyMap()
        val m = HashMap<String, Int>()
        try {
            for (f in c.fields) {
                val mod = f.modifiers
                if (!Modifier.isStatic(mod) || f.type != Int::class.javaPrimitiveType) continue
                try { m[f.name] = f.getInt(null) } catch (_: Throwable) { }
            }
        } catch (_: Throwable) { }
        constCache[d] = m
        m
    }

    fun instanceError(d: BydAutoDevice): String? = synchronized(lock) { instanceErrors[d] }

    /**
     * `getInstance(Context)`. Önce arka planda; "Looper" hatası verirse ana iş parçacığında bir kez daha.
     * İzin yoksa SecurityException → hata metni olarak saklanır.
     */
    suspend fun instance(d: BydAutoDevice): Any? {
        synchronized(lock) { instances[d]?.let { return it } }
        val c = classOf(d) ?: return null
        val m: Method = try {
            c.getMethod("getInstance", Context::class.java)
        } catch (t: Throwable) {
            synchronized(lock) { instanceErrors[d] = "getInstance(Context) yok: ${t.javaClass.simpleName}" }
            return null
        }
        fun create(): Result<Any?> = runCatching { m.invoke(null, app) }
        var r = withContext(Dispatchers.IO) { create() }
        if (r.isFailure && describe(unwrap(r.exceptionOrNull()!!)).contains("Looper")) {
            r = withTimeoutOrNull(3_000) { withContext(Dispatchers.Main) { create() } } ?: Result.failure(IllegalStateException("ana iş parçacığı zaman aşımı"))
        }
        val inst = r.getOrNull()
        synchronized(lock) {
            if (inst != null) {
                instances[d] = inst
                instanceErrors.remove(d)
            } else {
                instanceErrors[d] = r.exceptionOrNull()?.let { describe(unwrap(it)) } ?: "getInstance null döndü"
            }
        }
        return inst
    }

    /** Sınıfta bu ad ve int parametre sayısıyla public yöntem var mı (yalnız üst veri; çağırmaz). */
    fun hasMethod(d: BydAutoDevice, name: String): Boolean =
        try { classOf(d)?.methods?.any { it.name == name } == true } catch (_: Throwable) { false }

    private fun findIntMethod(c: Class<*>, name: String, params: Int): Method? = try {
        c.methods.firstOrNull { m ->
            m.name == name && m.parameterTypes.size == params && m.parameterTypes.all { it == Int::class.javaPrimitiveType }
        }
    } catch (_: Throwable) { null }

    /**
     * Beyaz listeli yöntemi çağırır. Parametreler yalnız int. Liste dışı her çağrı reddedilir ve yöntem hiç aranmaz.
     */
    suspend fun call(d: BydAutoDevice, method: String, vararg args: Int): Call {
        val verdict = BydAutoMethodPolicy.check(d, method, args.size)
        if (verdict is BydAutoMethodPolicy.Verdict.Rejected) return Call.Fail(false, true, "Reddedildi: ${verdict.reason}")
        val inst = instance(d) ?: return Call.Fail(
            instanceError(d)?.contains("SecurityException") == true, false,
            instanceError(d) ?: "${d.simpleName} yok",
        )
        val m = findIntMethod(inst.javaClass, method, args.size)
            ?: return Call.Fail(false, false, "${d.simpleName}.$method yok (gizli API ya da farklı yazılım sürümü)")
        return withContext(Dispatchers.IO) {
            try {
                Call.Ok(m.invoke(inst, *args.toTypedArray()))
            } catch (t: Throwable) {
                val c = unwrap(t)
                Call.Fail(c is SecurityException, false, describe(c))
            }
        }
    }

    suspend fun number(d: BydAutoDevice, method: String, vararg args: Int): Number? =
        (call(d, method, *args) as? Call.Ok)?.value as? Number

    suspend fun int(d: BydAutoDevice, method: String, vararg args: Int): Int? = number(d, method, *args)?.toInt()

    // ------------------------------------------------------------------ izinler

    fun permissionState(perm: String): BydPermState {
        val pm = app.packageManager
        val info: PermissionInfo = try {
            pm.getPermissionInfo(perm, 0)
        } catch (_: Throwable) {
            return BydPermState(perm, defined = false, protection = null, granted = null)
        }
        val level = when (info.protection) { // minSdk 29 ≥ 28

            PermissionInfo.PROTECTION_NORMAL -> "normal"
            PermissionInfo.PROTECTION_DANGEROUS -> "dangerous"
            PermissionInfo.PROTECTION_SIGNATURE -> "signature"
            else -> "signature|privileged"
        }
        val granted = app.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED
        return BydPermState(perm, defined = true, protection = level, granted = granted)
    }

    val ownPackage: String get() = app.packageName

    companion object {
        /** DiLink 5 (byd-trip-stats), Shark 6 (SharkHub) ve DiLink sürümlerinde sınıfları taşıdığı bildirilen BYD paketleri. */
        val CANDIDATE_PACKAGES = listOf("com.byd.data.collect", "com.byd.hvac", "com.byd.autoservice")

        @Volatile private var instance: BydAutoReflect? = null
        fun get(ctx: Context): BydAutoReflect =
            instance ?: synchronized(this) { instance ?: BydAutoReflect(ctx).also { instance = it } }

        fun unwrap(t: Throwable): Throwable {
            var c: Throwable = t
            while (c is InvocationTargetException && c.targetException != null) c = c.targetException
            return c
        }

        fun describe(t: Throwable): String = "${t.javaClass.simpleName}: ${t.message ?: ""}".trim().take(160)
    }
}
