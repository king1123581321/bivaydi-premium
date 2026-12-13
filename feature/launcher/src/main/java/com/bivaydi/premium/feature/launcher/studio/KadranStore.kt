package com.bivaydi.premium.feature.launcher.studio

import java.io.File

/** Kayıtlı kullanıcı tasarımı. [source]: "atölye", "telefon" (CarLink) ya da "içe aktarma". */
data class SavedKadran(val id: String, val name: String, val json: String, val source: String, val savedAtMs: Long)

/**
 * Göstergede seçili Atölye tasarımı: kullanıcı kaydı ya da hazır galeri dosyası.
 * Metin biçimi: "user:<id>" / "gallery:<dosya>".
 */
sealed interface KadranRef {
    data class User(val id: String) : KadranRef
    data class Gallery(val file: String) : KadranRef

    fun wire(): String = when (this) { is User -> "user:$id"; is Gallery -> "gallery:$file" }

    companion object {
        private val SAFE = Regex("^[A-Za-z0-9._-]{1,80}$")
        fun parse(s: String?): KadranRef? {
            val t = s?.trim() ?: return null
            val v = t.substringAfter(':', "")
            if (!SAFE.matches(v) || v.contains("..")) return null
            return when {
                t.startsWith("user:") -> User(v)
                t.startsWith("gallery:") -> Gallery(v)
                else -> null
            }
        }
    }
}

/**
 * Kullanıcı tasarımlarının dosya deposu (saf java.io; birim testli). Her tasarım `<id>.json` + `<id>.meta`.
 * Kaydetmeden önce her zaman doğrulanır: geçersiz JSON diske yazılmaz. Yalnız tasarım verisi tutulur.
 */
class KadranStore(private val dir: File, private val now: () -> Long = System::currentTimeMillis) {
    companion object {
        const val MAX_DESIGNS = 60
        private val ID = Regex("^[a-z0-9-]{1,64}$")
        const val SOURCE_STUDIO = "atölye"
        const val SOURCE_PHONE = "telefon"
        const val SOURCE_IMPORT = "içe aktarma"

        fun slug(name: String): String {
            val map = mapOf('ç' to 'c', 'ğ' to 'g', 'ı' to 'i', 'ö' to 'o', 'ş' to 's', 'ü' to 'u', 'â' to 'a', 'î' to 'i', 'û' to 'u')
            return name.lowercase().map { c -> map[c] ?: c }.map { if (it in 'a'..'z' || it in '0'..'9') it else '-' }
                .joinToString("").replace(Regex("-+"), "-").trim('-').take(32).ifEmpty { "kadran" }
        }
    }

    sealed interface SaveResult {
        data class Ok(val design: SavedKadran) : SaveResult
        data class Invalid(val result: KadranResult) : SaveResult
        data class Failed(val reason: String) : SaveResult
    }

    private fun ensureDir(): Boolean = dir.isDirectory || dir.mkdirs()

    fun list(): List<SavedKadran> {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return emptyList()
        return files.mapNotNull { read(it.name.removeSuffix(".json")) }.sortedByDescending { it.savedAtMs }
    }

    fun get(id: String): SavedKadran? = if (ID.matches(id)) read(id) else null

    private fun read(id: String): SavedKadran? {
        if (!ID.matches(id)) return null
        val f = File(dir, "$id.json")
        if (!f.isFile || f.length() > KadranJson.MAX_CHARS * 2) return null
        val json = runCatching { f.readText() }.getOrNull() ?: return null
        val meta = runCatching { File(dir, "$id.meta").readLines() }.getOrDefault(emptyList())
            .mapNotNull { l -> l.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
        val name = KadranValidator.parse(json).spec?.name ?: meta["name"] ?: id
        return SavedKadran(id, name, json, meta["source"] ?: SOURCE_STUDIO, meta["saved"]?.toLongOrNull() ?: f.lastModified())
    }

    /**
     * Doğrular ve kaydeder. [name] verilirse tasarımın adı değiştirilir. [replaceId] verilirse o kaydın üstüne yazar.
     * Kayıt sınırı ([MAX_DESIGNS]) doluysa en eski "telefon" kaydı, o da yoksa hata.
     */
    fun save(json: String, source: String, name: String? = null, replaceId: String? = null): SaveResult {
        val r = KadranValidator.parse(json)
        val spec = r.spec ?: return SaveResult.Invalid(r)
        val root = if (!name.isNullOrBlank() && name.trim() != spec.name) {
            val n = name.trim().take(40)
            KadranJson.withString(spec.source, "name", n)
        } else spec.source
        val text = KadranJson.write(root) + "\n"
        if (!ensureDir()) return SaveResult.Failed("Klasör oluşturulamadı")
        val existing = list()
        val id = replaceId?.takeIf { ID.matches(it) && File(dir, "$it.json").isFile }
            ?: run {
                if (existing.size >= MAX_DESIGNS) {
                    val drop = existing.filter { it.source == SOURCE_PHONE }.minByOrNull { it.savedAtMs }
                        ?: return SaveResult.Failed("En çok $MAX_DESIGNS tasarım kaydedilebilir; önce birini silin")
                    delete(drop.id)
                }
                var base = "${slug(name ?: spec.name)}-${now().toString(36)}".take(64)
                var k = 0
                while (File(dir, "$base.json").exists()) base = "${base.take(60)}-${++k}"
                base
            }
        return try {
            val tmp = File(dir, "$id.json.tmp")
            tmp.writeText(text)
            val target = File(dir, "$id.json")
            if (!tmp.renameTo(target)) { target.delete(); if (!tmp.renameTo(target)) throw IllegalStateException("yazılamadı") }
            val finalName = KadranValidator.parse(text).spec?.name ?: spec.name
            File(dir, "$id.meta").writeText("source=$source\nsaved=${now()}\nname=${finalName.replace("\n", " ")}\n")
            SaveResult.Ok(SavedKadran(id, finalName, text, source, now()))
        } catch (e: Exception) {
            SaveResult.Failed("Kaydedilemedi: ${e.message ?: "dosya hatası"}")
        }
    }

    fun rename(id: String, name: String): SaveResult {
        val d = get(id) ?: return SaveResult.Failed("Tasarım bulunamadı")
        return save(d.json, d.source, name, replaceId = id)
    }

    fun delete(id: String): Boolean {
        if (!ID.matches(id)) return false
        File(dir, "$id.meta").delete()
        val ok = File(dir, "$id.json").delete()
        if (KadranRef.parse(activeWire()) == KadranRef.User(id)) setActive(null)
        return ok
    }

    // ---- seçili tasarım

    fun activeWire(): String? = runCatching { File(dir, "active.txt").takeIf { it.isFile }?.readText()?.trim() }.getOrNull()?.ifEmpty { null }

    fun active(): KadranRef? = KadranRef.parse(activeWire())

    fun setActive(ref: KadranRef?) {
        if (!ensureDir()) return
        val f = File(dir, "active.txt")
        if (ref == null) f.delete() else f.writeText(ref.wire())
    }

    // ---- telefondan (CarLink) gelen, henüz görülmemiş tasarımlar

    fun unseenPhone(): List<String> =
        runCatching { File(dir, "phone-unseen.txt").readLines() }.getOrDefault(emptyList()).filter { ID.matches(it) && get(it) != null }

    fun addUnseenPhone(id: String) {
        if (!ensureDir() || !ID.matches(id)) return
        File(dir, "phone-unseen.txt").writeText((unseenPhone().filter { it != id } + id).takeLast(20).joinToString("\n"))
    }

    fun clearUnseenPhone() { File(dir, "phone-unseen.txt").delete() }
}
