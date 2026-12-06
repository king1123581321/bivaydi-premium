package com.bivaydi.premium.core.vehicle.memory

import kotlin.math.exp
import kotlin.math.pow

/** Uygulamanın sürüşteki rolü (sürerken navigasyon ve müzik korunur). */
enum class AppKind { NAVIGATION, MEDIA, OTHER }

/**
 * Bir paket hakkında cihazda bilinenler. Hiçbiri cihaz dışına gönderilmez.
 * Bilinmeyen değer null bırakılır; politika onu tarafsız kabul eder (tahmin uydurmaz).
 */
data class AppUsage(
    val packageName: String,
    val label: String = packageName,
    /** Son ön plan kullanımı (UsageStats ya da bu uygulamanın başlatma kaydı); bilinmiyorsa null. */
    val lastUsedMs: Long? = null,
    /** Zamanla yarılanan açılış puanı (LaunchRanking.decayed); 0 = bilinmiyor/hiç. */
    val launchScore: Double = 0.0,
    /** Son 7 gündeki ön plan süresi (dk); kullanım erişimi yoksa null. */
    val foregroundMinutes7d: Double? = null,
    /** Tahmini bellek (PSS, KB) — yalnız ayrıcalıklı kabukta `dumpsys meminfo` ile bilinir. */
    val estimatedPssKb: Long? = null,
    /** Sistem uygulaması (FLAG_SYSTEM) — asla kapatılmaz. */
    val isSystem: Boolean = false,
    /** ApplicationInfo.category ham değeri (-1 = tanımsız). */
    val androidCategory: Int = -1,
)

/** O anki koşullar. */
data class CleanContext(
    val nowMs: Long,
    val driving: Boolean,
    /** 0..23 */
    val hourOfDay: Int,
    /** Ön planda görünen paketler (asla dokunulmaz). */
    val foreground: Set<String> = emptySet(),
    /** Çağıranın ayrıca koruduğu paketler: kendi paketimiz, klavye, başlatıcı, aktif medya oturumu, kullanımda navigasyon. */
    val protectedPackages: Set<String> = emptySet(),
    /** Yerel saat dilimi farkı (ms); [hourOfDay] ile aynı tabanda son kullanım saatini bulmak için. */
    val tzOffsetMs: Long = 0L,
)

data class ScoredCandidate(
    val packageName: String,
    val label: String,
    /** 0..~1.5; yüksek = kapatmaya daha uygun. */
    val score: Double,
    /** İnsan okunur gerekçeler (arayüzde "Neden?" satırı). */
    val reasons: List<String>,
    val estimatedPssKb: Long?,
)

data class KeptApp(val packageName: String, val label: String, val reason: String)

/** Bir temizlik turunun planı: kapatılacaklar + neden korunanlar (şeffaflık için ikisi de gösterilir). */
data class CleanPlan(val targets: List<ScoredCandidate>, val kept: List<KeptApp>)

/**
 * Öğrenilmiş "kapatma cezası": kullanıcı kapatılan uygulamayı kısa sürede yeniden açtıysa o uygulama
 * bir dahaki sefere daha geç kapatılır. Değer 0..[MAX] arası, [HALF_LIFE_MS] ile yarılanarak unutulur.
 */
data class Penalty(val value: Double, val updatedMs: Long)

object SmartCleanPolicy {
    /** Bu puanın altındaki adaylar kapatılmaz. */
    const val MIN_SCORE = 0.35
    const val MAX_TARGETS = 12
    /** Kapatılan uygulama bu süre içinde yeniden açılırsa "yanlış karar" sayılır. */
    const val REOPEN_WINDOW_MS = 10L * 60 * 1000
    const val PENALTY_STEP = 0.35
    const val PENALTY_RECOVERY = 0.08
    const val PENALTY_MAX = 0.9
    const val PENALTY_HALF_LIFE_MS = 14L * 24 * 60 * 60 * 1000
    /** Navigasyon uygulaması son bu kadar sürede kullanıldıysa "kullanımda" sayılır. */
    const val NAV_IN_USE_MS = 30L * 60 * 1000

    // ApplicationInfo.CATEGORY_* (android.content.pm) — saf Kotlin testleri için sabit kopyası.
    private const val CATEGORY_AUDIO = 1
    private const val CATEGORY_VIDEO = 2
    private const val CATEGORY_MAPS = 6

    /** Asla dokunulmayan önekler: sistem, BYD, Google servisleri, bu uygulama. */
    val NEVER_PREFIXES = listOf(
        "android", "com.android.", "com.google.android.gms", "com.google.android.gsf",
        "com.google.android.inputmethod", "com.google.android.projection.gearhead",
        "com.byd.", "com.bydauto.", "com.bivaydi.",
        "com.shihab.diplay", "com.carlinkit.", "cn.manstep.",
        "com.qualcomm.", "com.qti.", "com.mediatek.", "vendor.",
    )

    /** Paket adında geçerse korunur: projeksiyon/araç köprüleri (DiPlay, OverDrive, Carlinkit, AutoKit, ZLink…). */
    val NEVER_HINTS = listOf("overdrive", "diplay", "diauto", "carplay", "carlink", "autokit", "zlink", "phonemirror", "inputmethod", "keyboard")

    private val NAV_PACKAGES = setOf(
        "com.google.android.apps.maps", "com.waze", "ru.yandex.yandexnavi", "ru.yandex.yandexmaps",
        "com.here.app.maps", "net.osmand", "net.osmand.plus", "com.sygic.aura", "com.mapfactor.navigator",
        "com.tomtom.gplay.navapp", "com.navitel", "app.organicmaps", "com.mapswithme.maps.pro", "com.yandex.maps",
        "com.huawei.maps.app", "com.basarsoft.yolbil", "com.sygic.fleet",
    )
    private val MEDIA_PACKAGES = setOf(
        "com.spotify.music", "com.google.android.apps.youtube.music", "com.google.android.youtube",
        "com.apple.android.music", "deezer.android.app", "com.soundcloud.android", "com.amazon.mp3",
        "fm.castbox.audiobook.radio.podcast", "com.google.android.apps.podcasts", "tunein.player",
        "com.audible.application", "com.turkcell.gncplay", "com.netflix.mediaclient", "com.blutv",
    )

    /** Paket asla kapatılmamalı mı (sistem/araç/projeksiyon)? */
    fun isNeverTouch(packageName: String, isSystem: Boolean, ownPackage: String? = null): Boolean {
        if (isSystem) return true
        if (packageName == ownPackage) return true
        if (!PackageNames.isValid(packageName)) return true
        val p = packageName.lowercase()
        if (NEVER_PREFIXES.any { p == it || p.startsWith(if (it.endsWith(".")) it else "$it.") || p == it.trimEnd('.') }) return true
        return NEVER_HINTS.any { p.contains(it) }
    }

    fun kindOf(app: AppUsage): AppKind = when {
        app.packageName in NAV_PACKAGES || app.androidCategory == CATEGORY_MAPS -> AppKind.NAVIGATION
        app.packageName in MEDIA_PACKAGES || app.androidCategory == CATEGORY_AUDIO || app.androidCategory == CATEGORY_VIDEO -> AppKind.MEDIA
        else -> AppKind.OTHER
    }

    /** Yarılanmış ceza. */
    fun penaltyNow(p: Penalty?, nowMs: Long): Double {
        if (p == null) return 0.0
        val dt = (nowMs - p.updatedMs).coerceAtLeast(0L).toDouble()
        return (p.value * 0.5.pow(dt / PENALTY_HALF_LIFE_MS)).coerceIn(0.0, PENALTY_MAX)
    }

    /** Neden korunduğu (null = aday olabilir). */
    fun keepReason(app: AppUsage, ctx: CleanContext, ownPackage: String?): String? {
        if (isNeverTouch(app.packageName, app.isSystem, ownPackage)) return "Sistem / araç uygulaması"
        if (app.packageName in ctx.foreground) return "Ekranda açık"
        if (app.packageName in ctx.protectedPackages) return "Kullanımda (müzik, navigasyon, klavye ya da başlatıcı)"
        val kind = kindOf(app)
        if (ctx.driving && kind != AppKind.OTHER) return if (kind == AppKind.NAVIGATION) "Sürüşte navigasyon korunur" else "Sürüşte müzik korunur"
        if (kind == AppKind.NAVIGATION) {
            val last = app.lastUsedMs
            if (last != null && ctx.nowMs - last in 0..NAV_IN_USE_MS) return "Navigasyon az önce kullanıldı"
        }
        return null
    }

    /**
     * Kapatma puanı (0 = asla, ~1 = kesin aday). Şeffaf, açıklanabilir bileşenler:
     *  - yakınlık: son kullanım üzerinden geçen saat (yeni kullanılan → düşük puan)
     *  - sıklık: başlatma puanı + haftalık ön plan süresi (sık kullanılan → düşük puan)
     *  - günün saati: genelde bu saatte kullanılıyorsa → düşük puan
     *  - bellek: tahmini PSS büyükse → yüksek puan
     *  - öğrenme: yakın zamanda "kapatıldı ama hemen yeniden açıldı" → ceza
     */
    fun score(app: AppUsage, ctx: CleanContext, penalty: Penalty?): ScoredCandidate {
        val reasons = mutableListOf<String>()
        val last = app.lastUsedMs
        val recency = if (last == null) {
            reasons += "Son kullanım bilinmiyor"
            0.6
        } else {
            val h = ((ctx.nowMs - last).coerceAtLeast(0L)) / 3_600_000.0
            reasons += when {
                h < 1 -> "${(h * 60).toInt().coerceAtLeast(1)} dk önce kullanıldı"
                h < 48 -> "${h.toInt()} sa önce kullanıldı"
                else -> "${(h / 24).toInt()} gündür kullanılmadı"
            }
            1.0 - exp(-h / 6.0)
        }
        val freq = app.launchScore + (app.foregroundMinutes7d ?: 0.0) / 30.0
        val keepFreq = freq / (freq + 3.0)
        if (freq >= 3.0) reasons += "Sık kullanılıyor"
        var s = recency * (1.0 - 0.7 * keepFreq)

        if (last != null) {
            val lastHour = (((last + ctx.tzOffsetMs) / 3_600_000L) % 24).toInt()
            val nowHour = ctx.hourOfDay
            val d = minOf((lastHour - nowHour + 24) % 24, (nowHour - lastHour + 24) % 24)
            if (d <= 1 && ctx.nowMs - last < 3L * 24 * 3_600_000) {
                s *= 0.7
                reasons += "Genelde bu saatlerde açılıyor"
            }
        }
        val pss = app.estimatedPssKb
        if (pss != null && pss > 0) {
            val mb = pss / 1024.0
            s *= 1.0 + minOf(mb / 400.0, 0.5)
            reasons += "≈ ${mb.toInt()} MB bellek"
        }
        val pen = penaltyNow(penalty, ctx.nowMs)
        if (pen > 0.01) {
            s *= 1.0 - pen
            reasons += "Daha önce kapatılınca hemen yeniden açtınız"
        }
        return ScoredCandidate(app.packageName, app.label, s, reasons, pss)
    }

    fun plan(
        apps: List<AppUsage>,
        ctx: CleanContext,
        penalties: Map<String, Penalty>,
        ownPackage: String?,
        maxTargets: Int = MAX_TARGETS,
        minScore: Double = MIN_SCORE,
    ): CleanPlan {
        val kept = mutableListOf<KeptApp>()
        val scored = mutableListOf<ScoredCandidate>()
        for (a in apps.distinctBy { it.packageName }) {
            val why = keepReason(a, ctx, ownPackage)
            if (why != null) { kept += KeptApp(a.packageName, a.label, why); continue }
            val c = score(a, ctx, penalties[a.packageName])
            if (c.score >= minScore) scored += c
            else kept += KeptApp(a.packageName, a.label, c.reasons.firstOrNull { it.contains("Sık") || it.contains("yeniden") || it.contains("saatlerde") } ?: "Yakın zamanda kullanıldı")
        }
        val targets = scored.sortedWith(compareByDescending<ScoredCandidate> { it.score }.thenBy { it.packageName }).take(maxTargets)
        return CleanPlan(targets, kept)
    }

    // ------------------------------------------------------------------ öğrenme

    fun onReopened(p: Penalty?, nowMs: Long): Penalty =
        Penalty((penaltyNow(p, nowMs) + PENALTY_STEP).coerceAtMost(PENALTY_MAX), nowMs)

    fun onStayedClosed(p: Penalty?, nowMs: Long): Penalty? {
        val v = penaltyNow(p, nowMs) - PENALTY_RECOVERY
        return if (v <= 0.01) null else Penalty(v, nowMs)
    }

    fun encodePenalties(m: Map<String, Penalty>): String =
        m.entries.sortedBy { it.key }.joinToString("\n") { (k, v) -> "$k;${v.value};${v.updatedMs}" }

    fun decodePenalties(s: String?): Map<String, Penalty> {
        if (s.isNullOrBlank()) return emptyMap()
        return s.lineSequence().mapNotNull { line ->
            val parts = line.split(';')
            if (parts.size != 3 || !PackageNames.isValid(parts[0])) return@mapNotNull null
            val v = parts[1].toDoubleOrNull() ?: return@mapNotNull null
            val t = parts[2].toLongOrNull() ?: return@mapNotNull null
            parts[0] to Penalty(v.coerceIn(0.0, PENALTY_MAX), t)
        }.toMap()
    }
}

/**
 * "Kapatıldı → 10 dk içinde yeniden açıldı mı?" takibi.
 * [pending]: paket → kapatılma zamanı. [lastUsed]: paket → bilinen son ön plan zamanı.
 */
object ReopenTracker {
    data class Outcome(val reopened: Set<String>, val stayedClosed: Set<String>, val stillPending: Map<String, Long>)

    fun reconcile(pending: Map<String, Long>, lastUsed: Map<String, Long>, nowMs: Long): Outcome {
        val reopened = mutableSetOf<String>()
        val closed = mutableSetOf<String>()
        val still = mutableMapOf<String, Long>()
        for ((pkg, at) in pending) {
            val used = lastUsed[pkg]
            when {
                used != null && used > at && used - at <= SmartCleanPolicy.REOPEN_WINDOW_MS -> reopened += pkg
                nowMs - at > SmartCleanPolicy.REOPEN_WINDOW_MS -> closed += pkg
                else -> still[pkg] = at
            }
        }
        return Outcome(reopened, closed, still)
    }

    fun encode(m: Map<String, Long>): String = m.entries.joinToString("\n") { "${it.key};${it.value}" }

    fun decode(s: String?): Map<String, Long> = s.orEmpty().lineSequence().mapNotNull { line ->
        val p = line.split(';')
        if (p.size != 2 || !PackageNames.isValid(p[0])) null else p[1].toLongOrNull()?.let { p[0] to it }
    }.toMap()
}

enum class AutoCleanReason { LOW_MEMORY, PERIODIC_DRIVING }

/** Otomatik (varsayılan kapalı) temizlik ne zaman çalışır. */
object AutoCleanPolicy {
    const val LOW_RATIO = 0.15
    const val DRIVING_PERIOD_MS = 30L * 60 * 1000
    /** Düşük bellekte bile art arda çalışmasın (sistemle "kapat-aç" döngüsüne girmesin). */
    const val MIN_GAP_MS = 5L * 60 * 1000

    fun decide(
        enabled: Boolean,
        availBytes: Long,
        totalBytes: Long,
        lowMemory: Boolean,
        driving: Boolean,
        lastAutoMs: Long,
        nowMs: Long,
    ): AutoCleanReason? {
        if (!enabled) return null
        val since = nowMs - lastAutoMs
        if (lastAutoMs > 0 && since < MIN_GAP_MS) return null
        val ratio = if (totalBytes > 0) availBytes.toDouble() / totalBytes else 1.0
        if (lowMemory || ratio < LOW_RATIO) return AutoCleanReason.LOW_MEMORY
        if (driving && (lastAutoMs <= 0 || since >= DRIVING_PERIOD_MS)) return AutoCleanReason.PERIODIC_DRIVING
        return null
    }
}

object PackageNames {
    private val RX = Regex("""^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$""")

    /** Kabuk komutuna yalnız bu biçimdeki adlar girer (komut enjeksiyonu yok). */
    fun isValid(name: String): Boolean = name.length <= 200 && RX.matches(name)
}

/** Kabuk çıktısı ayrıştırıcıları (saf; birim testli). */
object ShellParsers {
    /**
     * `id -u` ya da `id` çıktısından UID. "2000", "uid=2000(shell) gid=…" biçimlerini anlar.
     */
    fun uid(output: String?): Int? {
        val t = output?.trim().orEmpty()
        if (t.isEmpty()) return null
        t.toIntOrNull()?.let { return it }
        return Regex("""uid=(\d+)""").find(t)?.groupValues?.get(1)?.toIntOrNull()
    }

    /** ADB kabuğu (2000) ya da root (0) mu? Uygulama UID'si (10000+) ayrıcalıksızdır. */
    fun isPrivilegedUid(uid: Int?): Boolean = uid == 0 || uid == 2000

    /**
     * `dumpsys meminfo` "Total PSS by process:" (yoksa "Total RSS by process:") bölümünden
     * paket → KB toplamı. Süreç adındaki ":servis" eki pakete katılır.
     *   "    245,123K: com.foo.bar (pid 1234 / activities)"
     */
    fun meminfoByPackage(output: String?): Map<String, Long> {
        if (output.isNullOrBlank()) return emptyMap()
        val lines = output.lines()
        val start = lines.indexOfFirst { it.trim().startsWith("Total PSS by process") }
            .takeIf { it >= 0 } ?: lines.indexOfFirst { it.trim().startsWith("Total RSS by process") }
        if (start < 0) return emptyMap()
        val rx = Regex("""^\s*([\d,]+)\s*K:\s+([^\s(]+)\s+\(pid\s+\d+""")
        val out = LinkedHashMap<String, Long>()
        for (i in start + 1 until lines.size) {
            val line = lines[i]
            if (line.isBlank()) break
            val m = rx.find(line) ?: continue
            val kb = m.groupValues[1].replace(",", "").toLongOrNull() ?: continue
            val pkg = m.groupValues[2].substringBefore(':')
            if (!PackageNames.isValid(pkg)) continue
            out[pkg] = (out[pkg] ?: 0L) + kb
        }
        return out
    }
}
