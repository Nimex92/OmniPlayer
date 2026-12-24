package dev.nimex.omniplayer.api

import kotlinx.serialization.Serializable

@Serializable
data class User(val id: String, val email: String, val name: String, val role: String)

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
)

@Serializable
data class BecauseYouListen(val artist: Artist, val artists: List<Artist> = emptyList())

@Serializable
data class Recommendations(
    val becauseYouListen: List<BecauseYouListen> = emptyList(),
    val rediscover: List<Album> = emptyList(),
)
