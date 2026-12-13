package com.bivaydi.premium.feature.launcher.studio

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/** Hazır galeri tasarımı (assets/kadran klasöründeki .json dosyaları). */
data class GalleryKadran(val file: String, val spec: KadranSpec, val json: String)

/**
 * Kadran Atölyesi'nin süreç geneli durumu: kullanıcı tasarımları, hazır galeri ve göstergede seçili tasarım.
 * Presentation, ClusterCastActivity ve CarLink aynı süreçte bunu okur. Yalnız tasarım verisi; araca komut yok.
 */
object KadranStudio {
    private const val ASSET_DIR = "kadran"

    @Volatile private var store: KadranStore? = null
    private var gallery: List<GalleryKadran> = emptyList()

    private val _designs = MutableStateFlow<List<SavedKadran>>(emptyList())
    val designs: StateFlow<List<SavedKadran>> = _designs.asStateFlow()

    private val _active = MutableStateFlow<KadranSpec?>(null)
    /** Göstergede çizilecek Atölye tasarımı (null → galerinin ilki). */
    val active: StateFlow<KadranSpec?> = _active.asStateFlow()

    private val _activeRef = MutableStateFlow<KadranRef?>(null)
    val activeRef: StateFlow<KadranRef?> = _activeRef.asStateFlow()

    private val _phoneUnseen = MutableStateFlow<List<String>>(emptyList())
    /** CarLink ile telefondan gelen, Atölye'de henüz görülmemiş tasarım kimlikleri. */
    val phoneUnseen: StateFlow<List<String>> = _phoneUnseen.asStateFlow()

    /** İlk çağrıda depoyu ve galeriyi yükler; sonraki çağrılar ucuzdur. */
    @Synchronized
    fun ensure(context: Context): KadranStore {
        store?.let { return it }
        val app = context.applicationContext
        val s = KadranStore(File(app.filesDir, "kadran"))
        gallery = loadGallery(app)
        store = s
        refresh()
        return s
    }

    fun gallery(): List<GalleryKadran> = gallery

    private fun loadGallery(app: Context): List<GalleryKadran> = runCatching {
        app.assets.list(ASSET_DIR).orEmpty().filter { it.endsWith(".json") }.sorted().mapNotNull { f ->
            val text = app.assets.open("$ASSET_DIR/$f").bufferedReader().use { it.readText() }
            KadranValidator.parse(text).spec?.let { GalleryKadran(f, it, text) }
        }
    }.getOrDefault(emptyList())

    private fun refresh() {
        val s = store ?: return
        _designs.value = s.list()
        _phoneUnseen.value = s.unseenPhone()
        val ref = s.active()
        _activeRef.value = ref
        _active.value = resolve(ref) ?: gallery.firstOrNull()?.spec
    }

    fun resolve(ref: KadranRef?): KadranSpec? = when (ref) {
        null -> null
        is KadranRef.Gallery -> gallery.firstOrNull { it.file == ref.file }?.spec
        is KadranRef.User -> store?.get(ref.id)?.let { KadranValidator.parse(it.json).spec }
    }

    fun setActive(ref: KadranRef?) {
        store?.setActive(ref)
        refresh()
    }

    fun save(json: String, source: String, name: String? = null, replaceId: String? = null): KadranStore.SaveResult {
        val s = store ?: return KadranStore.SaveResult.Failed("Atölye hazır değil")
        return s.save(json, source, name, replaceId).also { refresh() }
    }

    fun rename(id: String, name: String): KadranStore.SaveResult {
        val s = store ?: return KadranStore.SaveResult.Failed("Atölye hazır değil")
        return s.rename(id, name).also { refresh() }
    }

    fun delete(id: String) { store?.delete(id); refresh() }

    fun clearPhoneUnseen() { store?.clearUnseenPhone(); refresh() }

    /**
     * CarLink `cluster_design` komutu: telefondan gelen tasarımı doğrular ve kaydeder (yalnız tasarım verisi).
     * [activate] true ise göstergede seçili yapar; araç hareket hâlindeyse çağıran etkinleştirmez.
     * Dönen: (başarılı mı, okunur ileti, kayıt kimliği).
     */
    fun receiveFromPhone(context: Context, json: String, name: String?, activate: Boolean): Triple<Boolean, String, String?> {
        val s = ensure(context)
        return when (val r = s.save(json, KadranStore.SOURCE_PHONE, name)) {
            is KadranStore.SaveResult.Ok -> {
                s.addUnseenPhone(r.design.id)
                if (activate) s.setActive(KadranRef.User(r.design.id))
                refresh()
                Triple(true, "Tasarım alındı: ${r.design.name}" + if (activate) " (göstergede seçildi)" else "", r.design.id)
            }
            is KadranStore.SaveResult.Invalid ->
                Triple(false, "Tasarım geçersiz: " + r.result.errors.take(3).joinToString("; ") { it.text() }, null)
            is KadranStore.SaveResult.Failed -> Triple(false, r.reason, null)
        }
    }
}
