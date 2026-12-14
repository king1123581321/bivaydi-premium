package com.bivaydi.premium.feature.media.music

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.storage.StorageManager
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Yerel müzik kitaplığı (MediaStore, tüm harici birimler — USB bellek ve SD dahil: `VOLUME_EXTERNAL`).
 * İzin: `READ_EXTERNAL_STORAGE` (Android 13'e özel medya izinleri kullanılmaz; targetSdk 31).
 * MediaStore değişince (USB takıldı/çıkarıldı, tarama bitti) 1,5 sn gecikmeyle yeniden okunur.
 * Yalnız ses koleksiyonu okunur — video dosyaları kitaplığa hiç girmez.
 */
object LocalLibrary {
    private val _state = MutableStateFlow<LibraryState>(LibraryState.Loading)
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    @Volatile private var observing = false

    fun hasPermission(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    /** "Tüm dosyalara erişim" (API 30+, isteğe bağlı): .lrc sözleri dosya yanından okumak için. */
    fun hasAllFilesAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= 30) runCatching { Environment.isExternalStorageManager() }.getOrDefault(false) else true

    /** İlk açılışta ve izin verildikten sonra. */
    fun ensureLoaded(ctx: Context) {
        val app = ctx.applicationContext
        if (!hasPermission(app)) { _state.value = LibraryState.NoPermission; return }
        if (_state.value is LibraryState.Ready && observing) return
        observe(app)
        refresh(app)
    }

    fun refresh(ctx: Context, delayMs: Long = 0L) {
        val app = ctx.applicationContext
        if (!hasPermission(app)) { _state.value = LibraryState.NoPermission; return }
        job?.cancel()
        job = scope.launch {
            if (delayMs > 0) delay(delayMs)
            if (_state.value !is LibraryState.Ready) _state.value = LibraryState.Loading
            val tracks = runCatching { queryTracks(app) }.getOrDefault(emptyList())
            val playlists = runCatching { queryPlaylists(app, tracks) }.getOrDefault(emptyList())
            val favs = MusicHistory.favorites(app)
            val byUri = tracks.associateBy { it.uri }
            val favorites = Playlist("fav", "Beğenilenler", favs.mapNotNull { byUri[it] }, PlaylistKind.FAVORITES)
            _state.value = LibraryState.Ready(MusicLogic.buildLibrary(tracks, listOf(favorites) + playlists))
        }
    }

    /**
     * "Yeniden tara": takılı birimlerin kök klasörlerini sistem tarayıcısına verir (USB yeni takıldıysa ve sistem
     * henüz taramadıysa). Tarama bitince MediaStore gözlemcisi kitaplığı yeniler.
     */
    fun rescan(ctx: Context) {
        val app = ctx.applicationContext
        val roots = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 30) {
            runCatching {
                app.getSystemService(StorageManager::class.java)?.storageVolumes?.forEach { v ->
                    v.directory?.absolutePath?.let { roots += it }
                }
            }
        }
        if (roots.isEmpty()) {
            @Suppress("DEPRECATION") val ext = runCatching { Environment.getExternalStorageDirectory().absolutePath }.getOrNull()
            ext?.let { roots += it }
        }
        runCatching { MediaScannerConnection.scanFile(app, roots.toTypedArray(), null, null) }
        refresh(app, 1_000L)
    }

    private fun observe(app: Context) {
        if (observing) return
        observing = true
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { refresh(app, 1_500L) }
        }
        runCatching {
            app.contentResolver.registerContentObserver(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL), true, observer)
        }
    }

    private fun queryTracks(app: Context): List<Track> {
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        @Suppress("DEPRECATION")
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.VOLUME_NAME,
            MediaStore.Audio.Media.RELATIVE_PATH,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.DATE_ADDED,
        )
        val out = ArrayList<Track>()
        app.contentResolver.query(collection, projection, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, null)?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val iAlbum = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val iAlbumId = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val iDur = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val iTrack = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
            val iYear = c.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
            val iVol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.VOLUME_NAME)
            val iRel = c.getColumnIndexOrThrow(MediaStore.Audio.Media.RELATIVE_PATH)
            val iName = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            @Suppress("DEPRECATION") val iData = c.getColumnIndex(MediaStore.Audio.Media.DATA)
            val iAdded = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            while (c.moveToNext()) {
                val id = c.getLong(iId)
                val name = c.getString(iName).orEmpty()
                // TRACK: 1003 = 1. disk 3. parça → sıralamada disk de korunur.
                out += Track(
                    id = id,
                    uri = ContentUris.withAppendedId(collection, id).toString(),
                    title = MusicLogic.clean(c.getString(iTitle), MusicLogic.titleFromFile(name)),
                    artist = MusicLogic.clean(c.getString(iArtist), MusicLogic.UNKNOWN_ARTIST),
                    album = MusicLogic.clean(c.getString(iAlbum), MusicLogic.UNKNOWN_ALBUM),
                    albumId = c.getLong(iAlbumId),
                    durationMs = c.getLong(iDur),
                    trackNo = c.getInt(iTrack),
                    year = c.getInt(iYear),
                    volume = c.getString(iVol).orEmpty(),
                    relativePath = c.getString(iRel).orEmpty(),
                    displayName = name,
                    path = if (iData >= 0) c.getString(iData) else null,
                    dateAddedSec = c.getLong(iAdded),
                )
            }
        }
        return out
    }

    /** MediaStore çalma listeleri (API 31'de eskimiş ama okunuyor; başka uygulamanınkiler görünmeyebilir). */
    @Suppress("DEPRECATION")
    private fun queryPlaylists(app: Context, tracks: List<Track>): List<Playlist> {
        val byId = tracks.associateBy { it.id }
        val out = ArrayList<Playlist>()
        val uri = MediaStore.Audio.Playlists.getContentUri(MediaStore.VOLUME_EXTERNAL)
        app.contentResolver.query(uri, arrayOf(MediaStore.Audio.Playlists._ID, MediaStore.Audio.Playlists.NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val pid = c.getLong(0)
                val name = c.getString(1).orEmpty().ifBlank { "Çalma listesi" }
                val members = ArrayList<Track>()
                runCatching {
                    app.contentResolver.query(
                        MediaStore.Audio.Playlists.Members.getContentUri(MediaStore.VOLUME_EXTERNAL, pid),
                        arrayOf(MediaStore.Audio.Playlists.Members.AUDIO_ID), null, null,
                        MediaStore.Audio.Playlists.Members.PLAY_ORDER,
                    )?.use { m -> while (m.moveToNext()) byId[m.getLong(0)]?.let { members += it } }
                }
                out += Playlist("ms:$pid", name, members, PlaylistKind.SYSTEM)
            }
        }
        return out.sortedBy { MusicLogic.sortKey(it.name) }
    }
}
