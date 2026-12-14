package com.bivaydi.premium.link

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Araç ekranındaki "Telefon bağlı · kamera izleniyor" rozetinin kaynağı (gizli izleme yok). Yönetici yazar,
 * LocksOffBadge okur (rozet tüm üst katmanlarda görünür).
 */
object PhoneLinkIndicator {
    private val _text = MutableStateFlow<String?>(null)
    val text: StateFlow<String?> = _text.asStateFlow()

    internal fun update(t: String?) { _text.value = t }
}
