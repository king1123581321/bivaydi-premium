package com.bivaydi.premium.feature.media.music

/**
 * Müzik uygulamasının veri modelleri (yalnız `val`, salt okunur listeler). Yerel parçalar MediaStore'dan
 * ([LocalLibrary]); kimlik = içerik adresi ([uri]) — kuyruk, geçmiş ve kaldığı yerden devam bununla eşleşir.
 */
data class Track(
    val id: Long,
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val trackNo: Int = 0,
    val year: Int = 0,
    /** MediaStore birimi: "external_primary" (dahili) ya da USB/SD birim kimliği (ör. "1a2b-3c4d"). */
    val volume: String = "",
    /** Birim içindeki göreli klasör ("Music/Tarkan/"). */
    val relativePath: String = "",
    val displayName: String = "",
    /** Dosya yolu (varsa; yalnız .lrc araması için). */
    val path: String? = null,
    val dateAddedSec: Long = 0L,
)

data class Album(val key: String, val title: String, val artist: String, val year: Int, val tracks: List<Track>) {
    val cover: Track get() = tracks.first()
}

data class Artist(val name: String, val albums: List<Album>, val tracks: List<Track>)

data class Folder(val key: String, val volume: String, val path: String, val tracks: List<Track>) {
    /** Kısa ad: son klasör ("Tarkan"); kök ise birim adı. */
    val name: String get() = path.trimEnd('/').substringAfterLast('/').ifBlank { path.ifBlank { "/" } }
}

/** Çalma listesi: MediaStore (sistem), bivaydi "Beğenilenler" ya da (bağlıysa) Spotify. */
data class Playlist(val key: String, val name: String, val tracks: List<Track>, val kind: PlaylistKind)

enum class PlaylistKind { FAVORITES, SYSTEM }

data class LibrarySnapshot(
    val tracks: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val folders: List<Folder> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
) {
    val isEmpty: Boolean get() = tracks.isEmpty()
    fun trackByUri(uri: String): Track? = tracks.firstOrNull { it.uri == uri }
    fun album(key: String): Album? = albums.firstOrNull { it.key == key }
    fun artist(name: String): Artist? = artists.firstOrNull { it.name == name }
    fun folder(key: String): Folder? = folders.firstOrNull { it.key == key }
    fun playlist(key: String): Playlist? = playlists.firstOrNull { it.key == key }
}

/** Kitaplık durumu: izin yok / yükleniyor / hazır. */
sealed interface LibraryState {
    data object NoPermission : LibraryState
    data object Loading : LibraryState
    data class Ready(val library: LibrarySnapshot) : LibraryState
}

/** Senkron söz satırı (ms). */
data class LyricLine(val timeMs: Long, val text: String)

/** Kuyruktaki öğe (oynatıcının listesinden; [index] oynatıcıdaki sıra). */
data class QueueEntry(val index: Int, val uri: String, val title: String, val artist: String, val album: String)

/** Tekrar kipi (ExoPlayer REPEAT_MODE_* sırasıyla). */
enum class RepeatKind { OFF, ONE, ALL }

/** Yerel oynatıcının durumu ([MusicPlayer]). */
data class LocalPlayback(
    val connected: Boolean = false,
    val current: QueueEntry? = null,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val positionMs: Long = 0L,
    /** [positionMs]'in ölçüldüğü an (elapsedRealtime). */
    val positionAtMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffle: Boolean = false,
    val repeat: RepeatKind = RepeatKind.OFF,
    /** Çalma sırasına göre sıradakiler (karıştırma açıksa karışık sıra). */
    val upNext: List<QueueEntry> = emptyList(),
    val queueSize: Int = 0,
    val error: String? = null,
)

/** Şimdi Çalınıyor kaynak rozeti. */
enum class MusicSourceKind(val label: String) { LOCAL("Yerel"), SPOTIFY("Spotify"), YT_MUSIC("YT Music"), OTHER("Uygulama") }
