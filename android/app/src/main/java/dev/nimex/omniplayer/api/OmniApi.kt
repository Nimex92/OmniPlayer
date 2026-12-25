package dev.nimex.omniplayer.api

import dev.nimex.omniplayer.BuildConfig
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Cliente de la API. [baseUrl] se consulta en cada petición: la instancia de `AppGraph` sigue al servidor de la
 * sesión actual; sin servidor (nunca se ha iniciado sesión) las peticiones fallan con [NoServerException].
 */
@OptIn(ExperimentalSerializationApi::class)
class OmniApi(
    private val baseUrl: () -> HttpUrl?,
    private val http: OkHttpClient,
    private val token: () -> String?,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : LibraryApi {
    constructor(
        baseUrl: HttpUrl,
        http: OkHttpClient,
        token: () -> String?,
        io: CoroutineDispatcher = Dispatchers.IO,
    ) : this({ baseUrl }, http, token, io)

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    @Serializable private class TracksEnv(val tracks: List<Track>)
    @Serializable private class AlbumsEnv(val albums: List<Album>)
    @Serializable private class AlbumItemsEnv(val items: List<Album>)
    @Serializable private class ArtistItemsEnv(val items: List<Artist>)
    @Serializable private class PlaylistItemsEnv(val items: List<Playlist>)
    @Serializable private class PlaylistEnv(val playlist: PlaylistDetail)
    @Serializable private class PlaylistSummaryEnv(val playlist: Playlist)
    @Serializable private class ProfileEnv(val profile: MyProfile)
    @Serializable private class UserProfileEnv(val profile: UserProfile)
    @Serializable private class TopArtistsEnv(val artists: List<TopArtist>)
    @Serializable private class DiscoverEnv(val artists: List<DiscoverArtist>)
    @Serializable private class ExternalArtistEnv(val artist: ExternalArtist, val tracks: List<ExternalTrack>)
    @Serializable private class ExternalTracksEnv(val tracks: List<ExternalTrack>)
    @Serializable private class UserEnv(val user: User)
    @Serializable private class LikesEnv(val trackIds: List<String> = emptyList())
    @Serializable private class AlbumEnv(val album: Album, val tracks: List<Track>)
    @Serializable private class ArtistEnv(val artist: Artist, val albums: List<Album>)
    @Serializable private class PlaybackEnv(val playback: PlaybackState? = null)
    @Serializable private class PlayIdEnv(val id: Long)

    suspend fun login(email: String, password: String): Session = post(
        "auth/login",
        buildJsonObject { put("email", email); put("password", password) },
        Session.serializer(),
    )

    suspend fun logout() {
        send(request("auth/logout").post(ByteArray(0).toRequestBody(null)).build())
    }

    suspend fun me(): User = get("auth/me", UserEnv.serializer()).user
    override suspend fun mix(): Mix = get("me/mix", Mix.serializer())
    override suspend fun recentAlbums(): List<Album> = get("me/recent", AlbumsEnv.serializer()).albums
    override suspend fun recommendations(): Recommendations = get("me/recommendations", Recommendations.serializer())
    override suspend fun likedTracks(): List<Track> = get("me/likes/tracks", TracksEnv.serializer()).tracks
    override suspend fun likedIds(): Set<String> = get("me/likes", LikesEnv.serializer()).trackIds.toSet()

    override suspend fun like(trackId: String) {
        send(request("me/likes", trackId).put(ByteArray(0).toRequestBody(null)).build())
    }

    override suspend fun unlike(trackId: String) {
        send(request("me/likes", trackId).delete().build())
    }

    override suspend fun playlists(): List<Playlist> = get("me/playlists", PlaylistItemsEnv.serializer()).items
    override suspend fun playlist(id: String): PlaylistDetail = get("playlists/$id", PlaylistEnv.serializer()).playlist

    override suspend fun albums(offset: Int, limit: Int, sort: String): List<Album> = get(
        "albums",
        AlbumItemsEnv.serializer(),
        query = mapOf("offset" to offset.toString(), "limit" to limit.toString(), "sort" to sort),
    ).items

    override suspend fun album(id: String): Pair<Album, List<Track>> =
        get("albums/$id", AlbumEnv.serializer()).let { it.album to it.tracks }

    override suspend fun artists(): List<Artist> = get("artists", ArtistItemsEnv.serializer()).items

    override suspend fun artist(id: String): Pair<Artist, List<Album>> =
        get("artists/$id", ArtistEnv.serializer()).let { it.artist to it.albums }

    override suspend fun track(id: String): Track = get("tracks/$id", Track.serializer())
    override suspend fun artistTop(id: String): List<Track> = get("artists/$id/top", TracksEnv.serializer()).tracks
    override suspend fun search(q: String): SearchResult = get("search", SearchResult.serializer(), query = mapOf("q" to q))

    override suspend fun savedPlaylists(): List<Playlist> =
        get("me/saved-playlists", PlaylistItemsEnv.serializer()).items

    override suspend fun setPlaylistPublic(id: String, isPublic: Boolean): Playlist {
        val body = buildJsonObject { put("isPublic", isPublic) }.toString().toRequestBody(jsonType)
        val text = send(request("me/playlists", id).patch(body).build())
        return withContext(io) { decode(PlaylistSummaryEnv.serializer(), text) }.playlist
    }

    override suspend fun createPlaylist(name: String): Playlist =
        post("me/playlists", buildJsonObject { put("name", name) }, PlaylistSummaryEnv.serializer()).playlist

    override suspend fun renamePlaylist(id: String, name: String): Playlist {
        val body = buildJsonObject { put("name", name) }.toString().toRequestBody(jsonType)
        val text = send(request("me/playlists", id).patch(body).build())
        return withContext(io) { decode(PlaylistSummaryEnv.serializer(), text) }.playlist
    }

    override suspend fun deletePlaylist(id: String) {
        send(request("me/playlists", id).delete().build())
    }

    override suspend fun addToPlaylist(id: String, trackIds: List<String>): PlaylistDetail =
        post(
            "me/playlists/$id/tracks",
            buildJsonObject { put("trackIds", JsonArray(trackIds.map { JsonPrimitive(it) })) },
            PlaylistEnv.serializer(),
        ).playlist

    override suspend fun removeFromPlaylist(id: String, entryId: Long): PlaylistDetail {
        val text = send(request("me/playlists", id, "entries", entryId.toString()).delete().build())
        return withContext(io) { decode(PlaylistEnv.serializer(), text) }.playlist
    }

    override suspend fun reorderPlaylist(id: String, entryIds: List<Long>): PlaylistDetail {
        val body = buildJsonObject { put("entryIds", JsonArray(entryIds.map { JsonPrimitive(it) })) }
            .toString().toRequestBody(jsonType)
        val text = send(request("me/playlists", id, "order").put(body).build())
        return withContext(io) { decode(PlaylistEnv.serializer(), text) }.playlist
    }

    override suspend fun radio(trackId: String): List<Track> = get("tracks/$trackId/radio", TracksEnv.serializer()).tracks

    override suspend fun savePlaylist(id: String) {
        send(request("me/saved-playlists", id).put(ByteArray(0).toRequestBody(null)).build())
    }

    override suspend fun unsavePlaylist(id: String) {
        send(request("me/saved-playlists", id).delete().build())
    }

    override suspend fun myProfile(): MyProfile = get("me/profile", ProfileEnv.serializer()).profile
    override suspend fun userProfile(id: String): UserProfile = get("users/$id", UserProfileEnv.serializer()).profile

    override suspend fun updateName(name: String): MyProfile {
        val body = buildJsonObject { put("name", name) }.toString().toRequestBody(jsonType)
        val text = send(request("me/profile").patch(body).build())
        return withContext(io) { decode(ProfileEnv.serializer(), text) }.profile
    }

    override suspend fun uploadAvatar(bytes: ByteArray, mimeType: String): MyProfile {
        val text = send(request("me/avatar").put(bytes.toRequestBody(mimeType.toMediaType())).build())
        return withContext(io) { decode(ProfileEnv.serializer(), text) }.profile
    }

    override suspend fun removeAvatar(): MyProfile {
        val text = send(request("me/avatar").delete().build())
        return withContext(io) { decode(ProfileEnv.serializer(), text) }.profile
    }

    override suspend fun topArtists(range: String, limit: Int?): List<TopArtist> =
        get("me/top/artists", TopArtistsEnv.serializer(), query = topQuery(range, limit)).artists

    override suspend fun topTracks(range: String, limit: Int?): List<Track> =
        get("me/top/tracks", TracksEnv.serializer(), query = topQuery(range, limit)).tracks

    private fun topQuery(range: String, limit: Int?): Map<String, String> =
        if (limit == null) mapOf("range" to range) else mapOf("range" to range, "limit" to limit.toString())

    override suspend fun discover(): List<DiscoverArtist> = get("me/discover", DiscoverEnv.serializer()).artists

    override suspend fun externalArtist(deezerId: Long): Pair<ExternalArtist, List<ExternalTrack>> =
        get("discover/artists/$deezerId", ExternalArtistEnv.serializer()).let { it.artist to it.tracks }

    override suspend fun externalSearch(q: String): List<ExternalTrack> =
        get("discover/search", ExternalTracksEnv.serializer(), query = mapOf("q" to q)).tracks

    override suspend fun startDownload(deezerTrackId: Long): DownloadJob =
        post("downloads", buildJsonObject { put("deezerTrackId", deezerTrackId) }, DownloadJob.serializer())

    override suspend fun downloadJob(id: String): DownloadJob = get("downloads/$id", DownloadJob.serializer())

    suspend fun playback(): PlaybackState? = get("me/playback", PlaybackEnv.serializer()).playback

    suspend fun savePlayback(state: PlaybackState) {
        val body = json.encodeToString(PlaybackState.serializer(), state).toRequestBody(jsonType)
        send(request("me/playback").put(body).build())
    }

    suspend fun startPlay(
        trackId: String,
        startedAt: Long,
        client: String,
        clientPlayId: String,
        msPlayed: Long? = null,
        completed: Boolean? = null,
    ): Long = post(
        "plays",
        buildJsonObject {
            put("trackId", trackId)
            put("startedAt", startedAt)
            put("client", client)
            put("clientPlayId", clientPlayId)
            if (msPlayed != null) put("msPlayed", msPlayed)
            if (completed != null) put("completed", completed)
        },
        PlayIdEnv.serializer(),
    ).id

    suspend fun updatePlay(id: Long, msPlayed: Long, completed: Boolean) {
        val body = buildJsonObject { put("msPlayed", msPlayed); put("completed", completed) }
            .toString().toRequestBody(jsonType)
        send(request("plays", id.toString()).patch(body).build())
    }

    fun streamUrl(trackId: String, quality: String): HttpUrl =
        url("tracks", trackId, "stream").newBuilder().addQueryParameter("quality", quality).build()

    fun coverUrl(trackId: String): HttpUrl = url("tracks", trackId, "cover")

    fun externalPictureUrl(deezerId: Long): HttpUrl = url("discover", "artists", deezerId.toString(), "picture")

    fun externalCoverUrl(deezerId: Long): HttpUrl = url("discover", "tracks", deezerId.toString(), "cover")

    /** Fragmento de 30 s de una canción de Deezer (con el Bearer, como las portadas). */
    fun externalPreviewUrl(deezerId: Long): HttpUrl = url("discover", "tracks", deezerId.toString(), "preview")

    fun avatarUrl(userId: String, version: Long): HttpUrl =
        url("users", userId, "avatar").newBuilder().addQueryParameter("v", version.toString()).build()

    // --- internos ---

    private fun url(vararg segments: String): HttpUrl {
        val b = (baseUrl() ?: throw NoServerException()).newBuilder()
        b.addPathSegment("api"); b.addPathSegment("v1")
        for (s in segments) for (part in s.split('/')) b.addPathSegment(part)
        return b.build()
    }

    /** Cada segmento puede llevar barras literales ("me/likes"); los ids se codifican como segmento. */
    private fun request(vararg segments: String, query: Map<String, String> = emptyMap()): Request.Builder {
        val b = url(*segments).newBuilder()
        query.forEach { (k, v) -> b.addQueryParameter(k, v) }
        val rb = Request.Builder().url(b.build())
            .header("User-Agent", "OmniPlayer-Android/${BuildConfig.VERSION_NAME}")
            .header("Accept", "application/json")
        token()?.let { rb.header("Authorization", "Bearer $it") }
        return rb
    }

    private suspend fun <T> get(
        path: String,
        ser: kotlinx.serialization.KSerializer<T>,
        query: Map<String, String> = emptyMap(),
    ): T {
        val text = send(request(path, query = query).get().build())
        return withContext(io) { decode(ser, text) }
    }

    private suspend fun <T> post(
        path: String,
        body: JsonObject,
        ser: kotlinx.serialization.KSerializer<T>,
    ): T {
        val text = send(request(path).post(body.toString().toRequestBody(jsonType)).build())
        return withContext(io) { decode(ser, text) }
    }

    private fun <T> decode(ser: kotlinx.serialization.KSerializer<T>, text: String): T = try {
        json.decodeFromString(ser, text)
    } catch (e: kotlinx.serialization.SerializationException) {
        throw ApiException(200, "Respuesta del servidor no válida")
    }

    private suspend fun send(request: Request): String {
        val response = http.newCall(request).await()
        // La lectura del cuerpo es E/S bloqueante: nunca en el hilo del llamador (puede ser el principal).
        return withContext(io) { readBody(response) }
    }

    private fun readBody(response: Response): String {
        response.use {
            val text = it.body?.string().orEmpty()
            if (it.isSuccessful) return text
            val msg = runCatching {
                json.parseToJsonElement(text).jsonObject["error"]?.jsonPrimitive?.contentOrNull
            }.getOrNull()
            if (it.code == 401) throw UnauthorizedException(msg ?: "Sesión no válida")
            throw ApiException(it.code, msg ?: "Error del servidor (${it.code})")
        }
    }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!cont.isCancelled) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                cont.resume(response) { response.close() }
            }
        })
    }
}
