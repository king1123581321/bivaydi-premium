package com.bivaydi.premium.feature.launcher

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * "bivaydi Gösterge" (app: `ClusterCastActivity`): OverDrive'ın "Gösterge paneline aktar" gibi yansıtıcıların
 * seçebileceği ayrı görevli (ayrı taskAffinity) gösterge etkinliği. Yansıtıcı tek görevi göstergeye taşıdığında
 * ana uygulama orta ekranda kalır.
 *
 * Bu etkinlik varsayılan olmayan bir ekranda görünürken [ClusterPresentationManager] AYNI ekrana bağlanmaz
 * (çift çizim olmasın). Karar saf fonksiyondur ([blocks]), birim testlidir.
 */
object ClusterCastPolicy {
    /** Android'in ana (orta) ekranı: `Display.DEFAULT_DISPLAY` (birim testte android.jar'a dokunmamak için kopya). */
    const val DEFAULT_DISPLAY = 0

    /** Yansıtma etkinliğinin işgal ettiği gösterge ekranı; görünmüyorsa ya da ana ekrandaysa null. */
    fun occupied(castDisplayId: Int?): Int? = castDisplayId?.takeIf { it != DEFAULT_DISPLAY && it >= 0 }

    /** [candidateDisplayId] ekranına Presentation/yedek etkinlik açılmamalı mı. */
    fun blocks(castDisplayId: Int?, candidateDisplayId: Int): Boolean {
        val occ = occupied(castDisplayId) ?: return false
        return occ == candidateDisplayId
    }
}

/**
 * Yansıtma etkinliğinin görünürlük durumu (süreç içi). Etkinlik onStart/yapılandırma değişiminde [visible],
 * onStop/onDestroy'da [hidden] çağırır; sahip belirteci eski bir örneğin yenisinin durumunu silmesini önler.
 */
object ClusterCastState {
    private val lock = Any()
    private var owner: Any? = null

    private val _displayId = MutableStateFlow<Int?>(null)
    /** Etkinliğin görünür olduğu ekran (ana ekran dahil); görünmüyorsa null. */
    val displayId: StateFlow<Int?> = _displayId.asStateFlow()

    /** Yönetici bağlanır: işgal edilen gösterge ekranı değişince (ana iş parçacığında) çağrılır. */
    @Volatile var onOccupiedChanged: ((Int?) -> Unit)? = null

    /** Göstergede (ana ekran dışında) görünüyorsa o ekran, yoksa null. */
    val occupiedDisplayId: Int? get() = ClusterCastPolicy.occupied(_displayId.value)

    fun blocks(candidateDisplayId: Int): Boolean = ClusterCastPolicy.blocks(_displayId.value, candidateDisplayId)

    fun visible(token: Any, displayId: Int) {
        val change: Pair<Int?, Int?> = synchronized(lock) {
            val before = occupiedDisplayId
            owner = token
            _displayId.value = displayId
            before to occupiedDisplayId
        }
        if (change.first != change.second) onOccupiedChanged?.invoke(change.second)
    }

    fun hidden(token: Any) {
        val before: Int? = synchronized(lock) {
            if (owner !== token) return
            val b = occupiedDisplayId
            owner = null
            _displayId.value = null
            b
        }
        if (before != null) onOccupiedChanged?.invoke(null)
    }

    /** Yalnız birim testleri için. */
    internal fun resetForTest() {
        synchronized(lock) { owner = null; _displayId.value = null }
        onOccupiedChanged = null
    }
}

/**
 * Ana ekranın (BivaydiRoot) canlı rota özeti ve harita yuvası; yansıtma etkinliği bunları okur. Ana uygulama hiç
 * açılmadıysa boş kalır ve etkinlik kendi yedeğini (CarPlay yönlendirmesi + rotasız harita) çizer.
 * Compose durumu olduğundan değişiklikler etkinliğin kompozisyonunu da günceller.
 */
object ClusterCastBridge {
    private var token: Any? = null
    var nav: NavSummary? by mutableStateOf(null)
        private set
    var mapSlot: MapSlot? by mutableStateOf(null)
        private set

    fun publish(owner: Any, nav: NavSummary, mapSlot: MapSlot) {
        token = owner
        if (this.nav != nav) this.nav = nav
        if (this.mapSlot !== mapSlot) this.mapSlot = mapSlot
    }

    fun clear(owner: Any) {
        if (token !== owner) return
        token = null
        nav = null
        mapSlot = null
    }
}

/** Uzun basışla tasarım döngüsü: harita kipi → tasarım 0 → … → son tasarım → harita kipi. Saf (birim testli). */
object ClusterCastCycle {
    /** (tasarım göster, tasarım sırası) → sonraki. */
    fun next(showDesign: Boolean, designIdx: Int, count: Int = ClusterDesign.entries.size): Pair<Boolean, Int> {
        val idx = designIdx.coerceIn(0, (count - 1).coerceAtLeast(0))
        return when {
            !showDesign -> true to 0
            idx >= count - 1 -> false to idx
            else -> true to idx + 1
        }
    }
}

/**
 * OverDrive'ı (yalnız AÇMAK için; komut yok) bulur. Paket adı sürüme göre değişebildiğinden başlatıcı listesinde
 * paket adı ya da etiketi "overdrive" içeren uygulama aranır. Saf seçim [pick] birim testlidir.
 */
object OverDriveLauncher {
    data class Candidate(val packageName: String, val label: String)

    fun pick(apps: List<Candidate>, selfPackage: String): Candidate? = apps
        .filter { it.packageName != selfPackage }
        .filter { it.packageName.contains("overdrive", ignoreCase = true) || it.label.replace(" ", "").contains("overdrive", ignoreCase = true) }
        .minByOrNull { if (it.packageName.contains("overdrive", ignoreCase = true)) 0 else 1 }

    fun find(context: Context): Candidate? = runCatching {
        val pm = context.packageManager
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val apps = pm.queryIntentActivities(q, 0).map {
            Candidate(it.activityInfo.packageName, it.loadLabel(pm)?.toString().orEmpty())
        }
        pick(apps, context.packageName)
    }.getOrNull()

    /** true = açıldı. */
    fun open(context: Context): Boolean {
        val c = find(context) ?: return false
        val i = context.packageManager.getLaunchIntentForPackage(c.packageName) ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(i) }.isSuccess
    }
}
