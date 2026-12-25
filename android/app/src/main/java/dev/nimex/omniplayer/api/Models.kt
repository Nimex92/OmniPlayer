package dev.nimex.omniplayer.api

import kotlinx.serialization.Serializable

@Serializable
data class User(val id: String, val email: String, val name: String, val role: String, val avatarVersion: Long? = null)

@Serializable
data class Person(val id: String, val name: String, val avatarVersion: Long? = null)

@Serializable
data class PlaylistOwner(val id: String, val name: String)

@Serializable
data class MyProfile(
    val id: String,
    val name: String,
    val email: String,
    val avatarVersion: Long? = null,
    val publicPlaylistCount: Int,
    val playsThisMonth: Int,
)

@Serializable
data class UserProfile(
    val id: String,
    val name: String,
    val avatarVersion: Long? = null,
    val publicPlaylistCount: Int,
    val playlists: List<Playlist> = emptyList(),
)

@Serializable
data class TopArtist(val id: String, val name: String, val coverTrackId: String? = null, val plays: Int)

@Serializable
data class Session(val token: String, val user: User)

@Serializable
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: String,
    val artistId: String,
    val trackNo: Int? = null,
    val discNo: Int? = null,
    val durationMs: Long? = null,
    val codec: String? = null,
    val bitrate: Int? = null,
    val hasCover: Boolean = false,
)

@Serializable
data class Album(
    val id: String,
    val title: String,
    val artist: String,
    val artistId: String,
    val year: Int? = null,
    val trackCount: Int,
    val durationMs: Long,
    val coverTrackId: String? = null,
)

@Serializable
data class Artist(
    val id: String,
    val name: String,
    val albumCount: Int,
    val trackCount: Int,
    val coverTrackId: String? = null,
)

@Serializable
data class Playlist(
    val id: String,
    val name: String,
    val trackCount: Int,
    val durationMs: Long,
    val coverTrackIds: List<String>,
    val createdAt: Long,
    val updatedAt: Long,
    val owner: PlaylistOwner? = null,
    val isPublic: Boolean = false,
    val saved: Boolean = false,
)

@Serializable
data class PlaylistEntry(val id: Long, val track: Track, val addedAt: Long)

@Serializable
data class PlaylistDetail(
    val id: String,
    val name: String,
    val trackCount: Int,
    val durationMs: Long,
    val coverTrackIds: List<String>,
    val createdAt: Long,
    val updatedAt: Long,
    val entries: List<PlaylistEntry>,
    val owner: PlaylistOwner? = null,
    val isPublic: Boolean = false,
    val saved: Boolean = false,
)

/** `trackIds` solo al guardar; `tracks` y `updatedAt` solo al leer. */
@Serializable
data class PlaybackState(
    val trackIds: List<String>? = null,
    val tracks: List<Track>? = null,
    val order: List<Int>,
    val index: Int,
    val positionMs: Long,
    val shuffle: Boolean,
    val repeat: String,
    val device: String? = null,
    val updatedAt: Long? = null,
)

@Serializable
data class SearchResult(
    val artists: List<Artist> = emptyList(),
    val albums: List<Album> = emptyList(),
    val tracks: List<Track> = emptyList(),
    val people: List<Person> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
)

@Serializable
data class BecauseYouListen(val artist: Artist, val artists: List<Artist> = emptyList())

@Serializable
data class Recommendations(
    val becauseYouListen: List<BecauseYouListen> = emptyList(),
    val rediscover: List<Album> = emptyList(),
)

/** El mix del día: sus canciones y la fecha (`yyyy-MM-dd`) para la que se generó. */
@Serializable
data class Mix(val tracks: List<Track>, val generatedFor: String)

/** Artista sugerido por «Descubre» (Deezer), con los artistas de la biblioteca que lo motivan. */
@Serializable
data class DiscoverArtist(val deezerId: Long, val name: String, val because: List<String> = emptyList())

@Serializable
data class ExternalArtist(val deezerId: Long, val name: String, val fans: Long = 0)

/** Canción de Deezer; [trackId] es el id propio si ya está en la biblioteca. */
@Serializable
data class ExternalTrack(
    val deezerId: Long,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long? = null,
    val trackId: String? = null,
)

/** Descarga de una canción de Deezer a la biblioteca del servidor. */
@Serializable
data class DownloadJob(
    val id: String,
    val deezerTrackId: Long,
    val title: String,
    val artist: String,
    val status: String,
    val progress: Double? = null,
    val error: String? = null,
    val trackId: String? = null,
) {
    val finished: Boolean get() = status == "done" || status == "failed"
}
