package com.bivaydi.premium.core.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * İçerik "Tam ekran" isteği (Medya web sayfaları, uygulama içi tarayıcı): açıkken uygulama kökü dock'u, araç kontrol
 * çubuğunu ve üst rozet/noktaları gizler; içerik kenardan kenara yayılır. Çıkış: geri tuşu ya da yüzen çıkış düğmesi.
 * Ekran ayrılınca (sekme değişimi, bölünmüş ekran) kök sıfırlar. Yalnız arayüz durumu; araca komut yok.
 */
object ContentFullScreen {
    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> = _active.asStateFlow()

    fun set(on: Boolean) { _active.value = on }
    fun toggle() { _active.value = !_active.value }
}
