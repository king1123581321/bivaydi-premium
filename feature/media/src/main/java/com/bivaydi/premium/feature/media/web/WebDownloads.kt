package com.bivaydi.premium.feature.media.web

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.URLUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** Saf yardımcılar (birim testli): dosya adı, APK algılama, boyut metni. */
object DownloadNames {
    private const val MAX_NAME = 120
    const val APK_MIME = "application/vnd.android.package-archive"

    /** Yol ayırıcıları, denetim karakterleri ve sistemde sorunlu işaretler atılır; boşsa "indirme". */
    fun safeFileName(raw: String?): String {
        val base = raw.orEmpty().substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[\\u0000-\\u001f\\u007f:*?\"<>|]"), "_")
            .trim().trimStart('.')
        if (base.isBlank()) return "indirme"
        if (base.length <= MAX_NAME) return base
        val ext = base.substringAfterLast('.', "").take(10)
        val stem = base.substringBeforeLast('.').take(MAX_NAME - ext.length - 1)
        return if (ext.isEmpty()) base.take(MAX_NAME) else "$stem.$ext"
    }

    fun isApk(fileName: String?, mime: String?): Boolean {
        val n = fileName.orEmpty().lowercase()
        return mime?.lowercase() == APK_MIME || n.endsWith(".apk") || n.endsWith(".apks") || n.endsWith(".xapk")
    }

    /** "12,4 MB" gibi (Türkçe ondalık virgül); bilinmiyorsa null. */
    fun sizeText(bytes: Long): String? = when {
        bytes <= 0L -> null
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        bytes < 1024L * 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576.0).replace('.', ',')
        else -> String.format(java.util.Locale.US, "%.2f GB", bytes / 1073741824.0).replace('.', ',')
    }
}

/** İndirilenler listesindeki bir satır (DownloadManager kaydı). */
data class DownloadItem(
    val id: Long,
    val title: String,
    val status: Status,
    val totalBytes: Long,
    val doneBytes: Long,
    val mime: String?,
    val apk: Boolean,
) {
    enum class Status { PENDING, RUNNING, PAUSED, DONE, FAILED }
    val progress: Float get() = if (totalBytes > 0) (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
}

/** İndirme başlarken gösterilen kısa bildirim (APK ise yalnız uyarı; kurulum yok). */
data class DownloadNotice(
    val fileName: String,
    val apk: Boolean,
    val failed: Boolean = false,
    /** Genel bilgi kapsülü (ör. "Adres kopyalandı"); indirme değil. */
    val info: Boolean = false,
    val stamp: Long = System.nanoTime(),
)

/**
 * Tarayıcı indirmeleri: Android DownloadManager → Download/bivaydi klasörü (targetSdk 31: genel İndirilenler'e yazma izni
 * gerekmez). APK dosyaları yalnız indirilir; bu uygulama hiçbir zaman otomatik kurmaz ve "Aç" ile kurulum başlatmaz.
 */
object WebDownloads {
    const val FOLDER = "bivaydi"

    private val _notice = MutableStateFlow<DownloadNotice?>(null)
    val notice: StateFlow<DownloadNotice?> = _notice.asStateFlow()
    fun clearNotice() { _notice.value = null }
    fun showInfo(text: String) { _notice.value = DownloadNotice(text, apk = false, info = true) }

    private fun dm(ctx: Context): DownloadManager? = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager

    /** WebView indirme dinleyicisinden çağrılır (ana iş parçacığı; DownloadManager.enqueue hızlıdır). */
    fun enqueue(ctx: Context, url: String, userAgent: String?, contentDisposition: String?, mime: String?) {
        val scheme = Uri.parse(url).scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            _notice.value = DownloadNotice("Bu bağlantı indirilemiyor", apk = false, failed = true)
            return
        }
        val name = DownloadNames.safeFileName(URLUtil.guessFileName(url, contentDisposition, mime))
        val apk = DownloadNames.isApk(name, mime)
        val ok = runCatching {
            val req = DownloadManager.Request(Uri.parse(url))
                .setTitle(name)
                .setDescription("bivaydi tarayıcı")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "$FOLDER/$name")
            mime?.takeIf { it.isNotBlank() }?.let(req::setMimeType)
            userAgent?.takeIf { it.isNotBlank() }?.let { req.addRequestHeader("User-Agent", it) }
            // Oturum gerektiren indirmeler (ör. Drive) için sayfanın çerezleri.
            runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
                ?.takeIf { it.isNotBlank() }?.let { req.addRequestHeader("Cookie", it) }
            dm(ctx)?.enqueue(req) != null
        }.getOrDefault(false)
        _notice.value = DownloadNotice(name, apk = apk, failed = !ok)
    }

    /** Bu uygulamanın indirmeleri (DownloadManager yalnız çağıran uygulamanınkileri döndürür), yeniden eskiye. */
    suspend fun list(ctx: Context): List<DownloadItem> = withContext(Dispatchers.IO) {
        val m = dm(ctx) ?: return@withContext emptyList()
        val out = ArrayList<DownloadItem>()
        runCatching {
            m.query(DownloadManager.Query()).use { c ->
                val iId = c.getColumnIndex(DownloadManager.COLUMN_ID)
                val iTitle = c.getColumnIndex(DownloadManager.COLUMN_TITLE)
                val iStatus = c.getColumnIndex(DownloadManager.COLUMN_STATUS)
                val iTotal = c.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                val iDone = c.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                val iMime = c.getColumnIndex(DownloadManager.COLUMN_MEDIA_TYPE)
                while (c.moveToNext()) {
                    val title = if (iTitle >= 0) c.getString(iTitle).orEmpty() else ""
                    val mime = if (iMime >= 0) c.getString(iMime) else null
                    val status = when (if (iStatus >= 0) c.getInt(iStatus) else 0) {
                        DownloadManager.STATUS_PENDING -> DownloadItem.Status.PENDING
                        DownloadManager.STATUS_RUNNING -> DownloadItem.Status.RUNNING
                        DownloadManager.STATUS_PAUSED -> DownloadItem.Status.PAUSED
                        DownloadManager.STATUS_SUCCESSFUL -> DownloadItem.Status.DONE
                        else -> DownloadItem.Status.FAILED
                    }
                    out += DownloadItem(
                        id = c.getLong(iId), title = title.ifBlank { "indirme" }, status = status,
                        totalBytes = if (iTotal >= 0) c.getLong(iTotal) else -1L,
                        doneBytes = if (iDone >= 0) c.getLong(iDone) else 0L,
                        mime = mime, apk = DownloadNames.isApk(title, mime),
                    )
                }
            }
        }
        out.sortedByDescending { it.id }
    }

    /** Kaydı ve dosyayı siler. */
    fun remove(ctx: Context, id: Long) { runCatching { dm(ctx)?.remove(id) } }

    /**
     * Tamamlanmış dosyayı uygun uygulamayla açar. APK için çağrılmaz (kurulum başlatılmaz); yine de çağrılırsa false döner.
     */
    fun open(ctx: Context, item: DownloadItem): Boolean {
        if (item.apk || item.status != DownloadItem.Status.DONE) return false
        val m = dm(ctx) ?: return false
        val uri = runCatching { m.getUriForDownloadedFile(item.id) }.getOrNull() ?: return false
        val type = item.mime?.takeIf { it.isNotBlank() } ?: runCatching { m.getMimeTypeForDownloadedFile(item.id) }.getOrNull()
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, type ?: "*/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { ctx.startActivity(intent); true }.getOrDefault(false)
    }

    /** Sistemin İndirilenler ekranını açar (klasörü göster). */
    fun showFolder(ctx: Context): Boolean {
        val intent = Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { ctx.startActivity(intent); true }.getOrDefault(false)
    }
}
