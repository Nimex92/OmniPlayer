package dev.nimex.omniplayer.auto

import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.data.CollectionEntity
import dev.nimex.omniplayer.data.FileEntity
import dev.nimex.omniplayer.data.OmniDatabase
import dev.nimex.omniplayer.data.TrackEntity
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest

/** Servidor falso con la biblioteca que se navega desde el coche. */
class AutoLibrary : Dispatcher() {
    @Volatile var status = 200
    @Volatile var mix = listOf("m1", "m2")
    @Volatile var body: String? = null

    /** Se llama al pedir el mix (para simular algo que pasa mientras llega la respuesta). */
    @Volatile var onMix: (() -> Unit)? = null

    fun trackJson(id: String, album: String = "al1") =
        """{"id":"$id","title":"Canción $id","artist":"Linkin Park","album":"Disco","albumId":"$album",
           "artistId":"ar1","trackNo":1,"discNo":1,"durationMs":1000,"hasCover":true}"""

    private fun tracks(ids: List<String>) = ids.joinToString(",", "[", "]") { trackJson(it) }

    private fun albumJson(id: String) =
        """{"id":"$id","title":"Disco $id","artist":"Linkin Park","artistId":"ar1","trackCount":3,"durationMs":3000,
           "coverTrackId":"t1"}"""

    private fun artistJson(id: String) =
        """{"id":"$id","name":"Artista $id","albumCount":1,"trackCount":3,"coverTrackId":"t1"}"""

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    override fun dispatch(request: RecordedRequest): MockResponse {
        if (status != 200) return MockResponse().setResponseCode(status).setBody("""{"error":"fallo"}""")
        body?.let { return json(it) }
        val url = request.requestUrl!!
        return when (url.encodedPath) {
            "/api/v1/me/mix" -> onMix?.invoke().let { _ -> json("""{"tracks":${tracks(mix)},"generatedFor":"2026-12-25"}""") }
            "/api/v1/me/recent" -> json("""{"albums":[${albumJson("al2")}]}""")
            "/api/v1/me/likes/tracks" -> json("""{"tracks":${tracks(listOf("t3", "t1"))}}""")
            "/api/v1/me/playlists" -> json(
                """{"items":[{"id":"pl1","name":"Para correr","trackCount":2,"durationMs":1,"coverTrackIds":["t2"],
                   "createdAt":1,"updatedAt":1}]}""",
            )
            "/api/v1/me/saved-playlists" -> json(
                """{"items":[{"id":"pl2","name":"Ruta","trackCount":3,"durationMs":1,"coverTrackIds":["t3"],
                   "createdAt":1,"updatedAt":1,"owner":{"id":"u2","name":"Ana"},"isPublic":true,"saved":true}]}""",
            )
            "/api/v1/playlists/pl1" -> json(
                """{"playlist":{"id":"pl1","name":"Para correr","trackCount":2,"durationMs":1,"coverTrackIds":[],
                   "createdAt":1,"updatedAt":1,"entries":[${
                    listOf("t2", "t5").mapIndexed { i, id -> """{"id":$i,"track":${trackJson(id)},"addedAt":1}""" }
                        .joinToString(",")
                }]}}""",
            )
            "/api/v1/albums/al1" -> json("""{"album":${albumJson("al1")},"tracks":${tracks(listOf("t1", "t2", "t3"))}}""")
            "/api/v1/albums" -> json("""{"items":[${albumJson("al1")},${albumJson("al2")}],"total":2}""")
            "/api/v1/artists" -> json("""{"items":[${(1..5).joinToString(",") { artistJson("ar$it") }}]}""")
            "/api/v1/artists/ar1" -> json("""{"artist":${artistJson("ar1")},"albums":[${albumJson("al1")}]}""")
            "/api/v1/tracks/t9" -> json(trackJson("t9"))
            "/api/v1/search" -> json(
                """{"tracks":[${trackJson("t1")}],"albums":[${albumJson("al1")}],"artists":[${artistJson("ar1")}]}""",
            )
            else -> MockResponse().setResponseCode(404).setBody("""{"error":"No existe"}""")
        }
    }
}

private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

fun localTrack(id: String, title: String = "Canción $id") = Track(
    id = id, title = title, artist = "Linkin Park", album = "Disco", albumId = "al1", artistId = "ar1",
    trackNo = id.filter { it.isDigit() }.toIntOrNull(), discNo = 1, durationMs = 1000, hasCover = true,
)

/** Guarda una colección descargada (con sus archivos en «done»). */
suspend fun OmniDatabase.seedDownloaded(key: String, title: String, tracks: List<Track>) {
    collections().upsert(CollectionEntity(key, title, tracks.firstOrNull()?.id, 1))
    collections().replaceTracks(key, tracks.map { it.id })
    tracks().upsertAll(
        tracks.map {
            TrackEntity(
                it.id, it.title, it.artist, it.album, it.albumId, it.artistId, it.trackNo, it.discNo, it.durationMs,
                json.encodeToString(Track.serializer(), it),
            )
        },
    )
    tracks.forEach { files().upsert(FileEntity(it.id, "done", 1, "music/${it.id}.flac", null, 1)) }
}
