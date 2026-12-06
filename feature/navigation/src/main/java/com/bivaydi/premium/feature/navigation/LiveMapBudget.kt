package com.bivaydi.premium.feature.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import com.bivaydi.premium.core.ui.PausedMapPlaceholder

/**
 * "Ekranda aynı anda en fazla 2 canlı harita" kuralı: her canlı harita (Leaflet/MapLibre WebView, DiPlay canlı haritası)
 * sıraya girer; sıradaki ilk [cap] tanesi canlıdır, sonrakiler duran yer tutucu gösterir. Biri kapanınca sıradaki canlanır.
 * Kuyruk dışarıdan verilir: uygulamada anlık durum listesi (yeniden çizim tetikler), testlerde düz liste.
 */
class LiveMapBudget(
    private val queue: MutableList<Any> = mutableListOf(),
    /** Sınır; [UNLIMITED] = tek ekranda olduğu gibi sınırsız (yapı değişmesin diye kayıt yine tutulur). */
    private val capSource: () -> Int = { DEFAULT_CAP },
) {
    val cap: Int get() = capSource().coerceAtLeast(0)

    val size: Int get() = queue.size

    fun request(token: Any) { if (queue.none { it === token }) queue.add(token) }

    fun release(token: Any) { queue.removeAll { it === token } }

    /**
     * Bu harita canlı mı? Sıradaysa sırası [cap]'ten küçükse; henüz sırada değilse (ilk çizim, kayıt bir kare sonra)
     * boş yer varsa canlı sayılır — böylece harita bir kare bile yer tutucu göstermez.
     */
    fun isLive(token: Any): Boolean {
        val c = cap
        val i = queue.indexOfFirst { it === token }
        return if (i >= 0) i < c else queue.size < c
    }

    companion object {
        const val DEFAULT_CAP = 2
        const val UNLIMITED = Int.MAX_VALUE
    }
}

/** Kök (bölünmüş ekran sahibi) verir; verilmezse (ör. gösterge penceresi) harita her zaman canlıdır. */
val LocalLiveMapBudget = staticCompositionLocalOf<LiveMapBudget?> { null }

/** İç içe harita (DiPlay → kendi haritamız) çift sayılmasın: kapsayan harita payı aldıysa içteki yeniden istemez. */
private val LocalLiveMapHeld = compositionLocalOf { false }

/** Compose için: kuyruk ve sınır anlık durumdur (değişince kapılar yeniden çizilir). */
@Composable
fun rememberLiveMapBudget(cap: Int): LiveMapBudget {
    val capState = remember { mutableIntStateOf(cap) }
    SideEffect { capState.intValue = cap }
    return remember { LiveMapBudget(mutableStateListOf(), { capState.intValue }) }
}

private class MapTicket(private val budget: LiveMapBudget) : RememberObserver {
    val token = Any()
    override fun onRemembered() = budget.request(token)
    override fun onForgotten() = budget.release(token)
    override fun onAbandoned() = budget.release(token)
}

/**
 * Canlı haritayı sınıra bağlar: pay varsa [content], yoksa duran harita yer tutucusu ([modifier] boyutunda).
 * Bütçe yoksa ya da üst harita payı zaten aldıysa doğrudan [content].
 */
@Composable
fun LiveMapGate(modifier: Modifier, content: @Composable () -> Unit) {
    val budget = LocalLiveMapBudget.current
    if (budget == null || LocalLiveMapHeld.current) {
        content()
        return
    }
    val ticket = remember(budget) { MapTicket(budget) }
    if (budget.isLive(ticket.token)) {
        CompositionLocalProvider(LocalLiveMapHeld provides true) { content() }
    } else {
        PausedMapPlaceholder(modifier)
    }
}
