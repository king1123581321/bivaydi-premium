package com.bivaydi.premium.core.vehicle.adb

import com.bivaydi.premium.core.vehicle.data.BydAutoPermissions
import com.bivaydi.premium.core.vehicle.memory.AnimationScales
import com.bivaydi.premium.core.vehicle.memory.PackageNames
import com.bivaydi.premium.core.vehicle.memory.SmartCleanPolicy

/**
 * Yerel ADB kabuğuna (UID 2000) gidebilecek komutların BEYAZ LİSTESİ. Listede olmayan her şey reddedilir.
 *
 * Kurallar (CLAUDE.md): araca hiçbir yazma yok → `service call`, `autoservice`, CAN, `setprop`, `reboot`,
 * `pm uninstall/disable`, `rm`, `input` vb. hiçbir biçimde geçemez. Kabuk metakarakterleri (`;`, `&`, `|`,
 * ters tırnak, `$`, tırnak, yönlendirme, yeni satır, `\`) karakter süzgecinde düşer; komutlar tek boşlukla
 * ayrılmış belirteçlerin TAM eşleşmesiyle kabul edilir (önek eşleşmesi yok).
 *
 * Saf Kotlin (birim testli). [ownPid] ve [dynamicProtected] Android tarafında bağlanır.
 */
class AdbCommandPolicy(
    private val ownPackage: String,
    private val listenerClass: String = NOTIFICATION_LISTENER_CLASS,
    private val ownPid: () -> Int = { -1 },
    /** O an korunması gerekenler: varsayılan başlatıcı, etkin klavyeler (Android tarafı doldurur). */
    private val dynamicProtected: () -> Set<String> = { emptySet() },
) {
    sealed interface Verdict {
        object Allowed : Verdict { override fun toString() = "Allowed" }
        data class Rejected(val reason: String) : Verdict
    }

    fun isAllowed(command: String): Boolean = check(command) == Verdict.Allowed

    fun check(command: String): Verdict {
        if (command.isEmpty() || command.length > MAX_LENGTH) return reject("uzunluk")
        if (!SAFE_CHARS.matches(command)) return reject("izin verilmeyen karakter")
        val t = command.split(' ')
        if (t.any { it.isEmpty() }) return reject("fazla boşluk")
        return when (t[0]) {
            "id" -> ok(t == listOf("id", "-u"))
            "cmd" -> ok(
                (t.size == 4 && t[1] == "notification" && t[2] in LISTENER_VERBS && t[3] == "$ownPackage/$listenerClass") ||
                    // Salt okunur: varsayılan ana ekran uygulaması hangisi (ana ekran tuşu yönlendirmesi).
                    command == RESOLVE_HOME,
            )
            "appops" -> ok(
                t.size == 5 && t[1] == "set" && t[2] == ownPackage && t[3] in APP_OPS && t[4] in APP_OP_MODES,
            )
            "settings" -> when {
                t.size == 4 && t[1] == "get" && t[2] == "global" && t[3] in AnimationScales.KEYS -> Verdict.Allowed
                t.size == 5 && t[1] == "put" && t[2] == "global" && t[3] in AnimationScales.KEYS && isScale(t[4]) -> Verdict.Allowed
                // "Aracın kontrol çubuğunu gizle → Her yerde (deneysel)": yalnız geri alınabilir değerler (SystemBarKeys).
                command == SystemBarKeys.GET_POLICY || command == SystemBarKeys.PUT_POLICY ||
                    command == SystemBarKeys.DELETE_POLICY -> Verdict.Allowed
                t.size == 3 && t[1] == "list" && t[2] in SystemBarKeys.NAMESPACES -> Verdict.Allowed
                t.size == 4 && t[1] == "get" && t[2] in SystemBarKeys.NAMESPACES && SystemBarKeys.isCandidateKey(t[3]) -> Verdict.Allowed
                t.size == 5 && t[1] == "put" && t[2] in SystemBarKeys.NAMESPACES && SystemBarKeys.isCandidate(t[3], t[4]) -> Verdict.Allowed
                else -> reject("settings: yalnız animasyon ölçekleri ve sistem çubuğu ayarları")
            }
            "am" -> when {
                t.size != 3 || t[1] != "kill" -> reject("am: yalnız 'am kill <paket>'")
                !PackageNames.isValid(t[2]) -> reject("geçersiz paket adı")
                isProtected(t[2]) -> reject("korunan paket: ${t[2]}")
                else -> Verdict.Allowed
            }
            "pm" -> ok(
                (t.size == 3 && t[1] == "trim-caches" && TRIM_SIZE.matches(t[2])) ||
                    t == listOf("pm", "list", "packages", "-3") ||
                    // Yalnız KENDİ paketimize, yalnız bildirilen BYDAuto okuma izinleri (+ klima SET) — BydAutoPermissions.DECLARED.
                    (t.size == 4 && t[1] == "grant" && t[2] == ownPackage && BydAutoPermissions.isGrantable(t[3])),
            )
            "dumpsys" -> ok(t in DUMPSYS_READS)
            "cat" -> ok(t == listOf("cat", "/proc/meminfo"))
            "logcat" -> ok(t.size == 3 && t[1] == "-d" && t[2] == "--pid=${ownPid()}" && ownPid() > 0)
            else -> reject("listede yok: ${t[0]}")
        }
    }

    fun isProtected(pkg: String): Boolean =
        AdbProtectedPackages.isProtected(pkg, ownPackage, runCatching(dynamicProtected).getOrDefault(emptySet()))

    private fun ok(cond: Boolean): Verdict = if (cond) Verdict.Allowed else reject("biçim beyaz listeyle eşleşmiyor")
    private fun reject(reason: String): Verdict = Verdict.Rejected(reason)

    /** 0 ile 10 arası, en çok iki ondalık ("0", "0.5", "1.0", "1.25"); AnimationScales.putCommand ile aynı alan. */
    private fun isScale(v: String): Boolean {
        if (!SCALE.matches(v)) return false
        val f = v.toFloatOrNull() ?: return false
        return f in 0f..10f
    }

    companion object {
        const val NOTIFICATION_LISTENER_CLASS = "com.bivaydi.premium.feature.media.NowPlayingListenerService"
        const val MAX_LENGTH = 256

        private val SAFE_CHARS = Regex("""^[A-Za-z0-9 ._/:=-]+$""")
        private val LISTENER_VERBS = setOf("allow_listener", "disallow_listener")
        val APP_OPS = setOf("GET_USAGE_STATS", "SYSTEM_ALERT_WINDOW")
        private val APP_OP_MODES = setOf("allow", "default")
        private val TRIM_SIZE = Regex("""^[1-9][0-9]{0,5}[KMG]?$""")
        private val SCALE = Regex("""^[0-9]{1,2}(\.[0-9]{1,2})?$""")
        private val DUMPSYS_READS = setOf(
            listOf("dumpsys", "meminfo"),
            listOf("dumpsys", "meminfo", "-c"),
            listOf("dumpsys", "activity", "processes"),
        )

        // ---- Hazır komut kurucular (UI / diğer modüller elle dize birleştirmesin) ----
        fun allowListener(ownPackage: String, cls: String = NOTIFICATION_LISTENER_CLASS) = "cmd notification allow_listener $ownPackage/$cls"
        fun disallowListener(ownPackage: String, cls: String = NOTIFICATION_LISTENER_CLASS) = "cmd notification disallow_listener $ownPackage/$cls"
        fun allowUsageStats(ownPackage: String) = "appops set $ownPackage GET_USAGE_STATS allow"
        fun allowOverlay(ownPackage: String) = "appops set $ownPackage SYSTEM_ALERT_WINDOW allow"
        /** BYDAuto çalışma anı izni (yalnız [BydAutoPermissions.isGrantable] adlar); geçersiz adda null. */
        fun grantBydAuto(ownPackage: String, perm: String): String? = BydAutoPermissions.grantCommand(ownPackage, perm)

        /** Varsayılan HOME etkinliğini SORGULAR (yazma yok). Çıktı: HomeLauncherParser.parseResolveActivity. */
        const val RESOLVE_HOME = "cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME"
    }
}

/** `am kill` için asla dokunulmayan paketler: sistem, BYD, Google servisleri, DiPlay, OverDrive, bu uygulama, başlatıcı, klavye. */
object AdbProtectedPackages {
    private val EXACT = setOf("android", "com.google.android.gms", "com.shihab.diplay", "com.android.systemui")
    private val PREFIXES = listOf("com.android.", "com.byd.", "com.bydauto.", "com.google.android.gms.", "com.bivaydi.")
    private val HINTS = listOf("overdrive", "diplay", "launcher", "inputmethod", "keyboard")

    fun isProtected(pkg: String, ownPackage: String, dynamic: Set<String> = emptySet()): Boolean {
        val p = pkg.lowercase()
        if (pkg == ownPackage || pkg in dynamic) return true
        if (p in EXACT) return true
        if (PREFIXES.any { p.startsWith(it) }) return true
        if (HINTS.any { p.contains(it) }) return true
        // Akıllı temizliğin "asla dokunma" listesi de (Qualcomm, Carlinkit, AutoKit, GMS çerçevesi…).
        return SmartCleanPolicy.isNeverTouch(pkg, isSystem = false, ownPackage = ownPackage)
    }
}
