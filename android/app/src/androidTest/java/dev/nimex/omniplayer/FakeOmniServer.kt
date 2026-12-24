package dev.nimex.omniplayer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Servidor de OmniPlayer falso para las pruebas en el emulador: una biblioteca pequeña inventada (en español), audio
 * WAV de silencio y portadas de colores generadas al vuelo. Nunca sale a internet.
 */
class FakeOmniServer : Dispatcher() {
    val server = MockWebServer().also { it.dispatcher = this }

    fun start(): String {
        server.start()
        return "http://127.0.0.1:${server.port}/"
    }

    fun stop() = server.shutdown()

    private data class T(val id: String, val title: String, val artistId: String, val albumId: String, val no: Int, val sec: Int)
    private data class A(val id: String, val title: String, val artistId: String, val year: Int)

    private val artists = mapOf(
        "ar1" to "Marea Alta",
        "ar2" to "Los Faros",
        "ar3" to "Clara Bruma",
        "ar4" to "Noche de Cometas",
    )
    private val albums = listOf(
        A("al1", "Luz de invierno", "ar1", 2021),
        A("al2", "Ciudades de papel", "ar2", 2019),
        A("al3", "Agua y sal", "ar3", 2023),
        A("al4", "Órbitas", "ar4", 2017),
    )
    private val tracks = listOf(
        T("t1", "Primera luz", "ar1", "al1", 1, 214),
        T("t2", "Escarcha", "ar1", "al1", 2, 187),
        T("t3", "Faro del norte", "ar1", "al1", 3, 241),
        T("t4", "Ventanas abiertas", "ar1", "al1", 4, 199),
        T("t5", "Calle mayor", "ar2", "al2", 1, 176),
        T("t6", "Papel mojado", "ar2", "al2", 2, 203),
        T("t7", "Mareas", "ar3", "al3", 1, 228),
        T("t8", "Sal en la piel", "ar3", "al3", 2, 195),
        T("t9", "Cometa azul", "ar4", "al4", 1, 262),
        T("t10", "Gravedad cero", "ar4", "al4", 2, 233),
    )

    private fun trackJson(t: T): String {
        val album = albums.first { it.id == t.albumId }
        return """{"id":"${t.id}","title":"${t.title}","artist":"${artists[t.artistId]}","album":"${album.title}",
            "albumId":"${t.albumId}","artistId":"${t.artistId}","trackNo":${t.no},"discNo":1,
            "durationMs":${t.sec * 1000},"codec":"flac","bitrate":920,"hasCover":true}"""
    }

    private fun albumJson(a: A): String {
        val ts = tracks.filter { it.albumId == a.id }
        return """{"id":"${a.id}","title":"${a.title}","artist":"${artists[a.artistId]}","artistId":"${a.artistId}",
            "year":${a.year},"trackCount":${ts.size},"durationMs":${ts.sumOf { it.sec } * 1000},
            "coverTrackId":"${ts.first().id}"}"""
    }

    private fun artistJson(id: String): String {
        val n = albums.count { it.artistId == id }
        val ts = tracks.filter { it.artistId == id }
        return """{"id":"$id","name":"${artists[id]}","albumCount":$n,"trackCount":${ts.size},"coverTrackId":"${ts.first().id}"}"""
    }

    private fun tracksJson(ts: List<T>) = ts.joinToString(",", "[", "]") { trackJson(it) }
    private fun byIds(vararg ids: String) = ids.map { id -> tracks.first { it.id == id } }

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    override fun dispatch(request: RecordedRequest): MockResponse {
        val url = request.requestUrl!!
        val path = url.encodedPath.removePrefix("/api/v1")
        val method = request.method
        return when {
            path == "/auth/login" -> json(
                """{"token":"token-de-prueba","user":{"id":"u1","email":"lucia@example.com","name":"Lucía","role":"user"}}""",
            )
            path == "/auth/logout" -> MockResponse().setResponseCode(204)
            path == "/auth/me" -> json("""{"user":{"id":"u1","email":"lucia@example.com","name":"Lucía","role":"user"}}""")
            path == "/me/mix" -> json("""{"tracks":${tracksJson(byIds("t7", "t1", "t9", "t5", "t3", "t8"))}}""")
            path == "/me/recent" -> json("""{"albums":[${albumJson(albums[0])},${albumJson(albums[1])}]}""")
            path == "/me/recommendations" -> json(
                """{"becauseYouListen":[{"artist":${artistJson("ar1")},"artists":[${artistJson("ar3")},${artistJson("ar4")}]}],
                   "rediscover":[${albumJson(albums[3])},${albumJson(albums[2])}]}""",
            )
            path == "/me/likes" -> json("""{"trackIds":["t1","t7"]}""")
            path.startsWith("/me/likes/") && path != "/me/likes/tracks" -> MockResponse().setResponseCode(204)
            path == "/me/likes/tracks" -> json("""{"tracks":${tracksJson(byIds("t1", "t7"))}}""")
            path == "/me/playlists" -> json(
                """{"items":[{"id":"pl1","name":"Para correr","trackCount":3,"durationMs":600000,
                   "coverTrackIds":["t9"],"createdAt":1,"updatedAt":1}]}""",
            )
            path == "/playlists/pl1" -> json(
                """{"playlist":{"id":"pl1","name":"Para correr","trackCount":3,"durationMs":600000,"coverTrackIds":["t9"],
                   "createdAt":1,"updatedAt":1,"entries":[${
                    byIds("t9", "t5", "t2").mapIndexed { i, t -> """{"id":$i,"track":${trackJson(t)},"addedAt":1}""" }
                        .joinToString(",")
                }]}}""",
            )
            path == "/me/profile" -> json(
                """{"profile":{"id":"u1","name":"Lucía","email":"lucia@example.com","avatarVersion":null,
                   "publicPlaylistCount":0,"playsThisMonth":0}}""",
            )
            path == "/me/saved-playlists" -> json("""{"items":[]}""")
            path == "/me/playback" && method == "GET" -> json("""{"playback":null}""")
            path == "/me/playback" -> MockResponse().setResponseCode(204)
            path == "/plays" -> json("""{"id":1}""")
            path.startsWith("/plays/") -> MockResponse().setResponseCode(204)
            path == "/albums" -> json("""{"items":${albums.joinToString(",", "[", "]") { albumJson(it) }},"total":${albums.size}}""")
            path.startsWith("/albums/") -> {
                val a = albums.firstOrNull { it.id == path.removePrefix("/albums/") } ?: return notFound()
                json("""{"album":${albumJson(a)},"tracks":${tracksJson(tracks.filter { it.albumId == a.id })}}""")
            }
            path == "/artists" -> json("""{"items":${artists.keys.joinToString(",", "[", "]") { artistJson(it) }}}""")
            path.startsWith("/artists/") && path.endsWith("/top") -> {
                val id = path.removePrefix("/artists/").removeSuffix("/top")
                json("""{"tracks":${tracksJson(tracks.filter { it.artistId == id })}}""")
            }
            path.startsWith("/artists/") -> {
                val id = path.removePrefix("/artists/")
                if (id !in artists) return notFound()
                json("""{"artist":${artistJson(id)},"albums":${albums.filter { it.artistId == id }.joinToString(",", "[", "]") { albumJson(it) }}}""")
            }
            path.startsWith("/tracks/") && path.endsWith("/stream") -> MockResponse()
                .setHeader("Content-Type", "audio/wav")
                .setBody(Buffer().write(SILENCE))
            path.startsWith("/tracks/") && path.endsWith("/cover") -> {
                val id = path.removePrefix("/tracks/").removeSuffix("/cover")
                MockResponse().setHeader("Content-Type", "image/png").setBody(Buffer().write(cover(id)))
            }
            path.startsWith("/tracks/") -> {
                val t = tracks.firstOrNull { it.id == path.removePrefix("/tracks/") } ?: return notFound()
                json(trackJson(t))
            }
            path == "/search" -> {
                val q = url.queryParameter("q").orEmpty().lowercase()
                val ts = tracks.filter { it.title.lowercase().contains(q) }
                val people = if ("ana".contains(q) && q.isNotEmpty()) """[{"id":"u2","name":"Ana","avatarVersion":null}]""" else "[]"
                val lists = if ("ruta".contains(q) && q.isNotEmpty()) {
                    """[{"id":"pl9","name":"Ruta del Cantábrico","trackCount":2,"durationMs":400000,"coverTrackIds":["t5"],
                       "createdAt":1,"updatedAt":1,"isPublic":true,"owner":{"id":"u2","name":"Ana"}}]"""
                } else {
                    "[]"
                }
                json("""{"artists":[],"albums":[],"tracks":${tracksJson(ts)},"people":$people,"playlists":$lists}""")
            }
            // Sin canal de dispositivos: el enlace reintenta en silencio y la app funciona como sin él.
            path == "/devices/socket" -> notFound()
            else -> notFound()
        }
    }

    private fun notFound() = MockResponse().setResponseCode(404).setBody("""{"error":"No existe"}""")

    companion object {
        /** 20 s de silencio en WAV (8 kHz, 8 bits, mono). */
        val SILENCE: ByteArray = wav(seconds = 20)

        private fun wav(seconds: Int): ByteArray {
            val rate = 8000
            val data = ByteArray(rate * seconds) { 0x80.toByte() }
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray()); putInt(36 + data.size); put("WAVE".toByteArray())
                put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(rate); putInt(rate)
                putShort(1); putShort(8)
                put("data".toByteArray()); putInt(data.size)
            }.array()
            return header + data
        }

        private val PALETTE = listOf(
            0xFF8B5CF6.toInt() to 0xFFD946EF.toInt(),
            0xFF0EA5E9.toInt() to 0xFF6366F1.toInt(),
            0xFFF97316.toInt() to 0xFFDB2777.toInt(),
            0xFF14B8A6.toInt() to 0xFF0F766E.toInt(),
            0xFFFACC15.toInt() to 0xFFEA580C.toInt(),
        )

        /** Portada de prueba: un degradado de color según la canción. */
        fun cover(id: String): ByteArray {
            val (a, b) = PALETTE[(id.filter { it.isDigit() }.toIntOrNull() ?: 0) % PALETTE.size]
            val bmp = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
            val paint = Paint().apply { shader = LinearGradient(0f, 0f, 300f, 300f, a, b, Shader.TileMode.CLAMP) }
            Canvas(bmp).drawRect(0f, 0f, 300f, 300f, paint)
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            return out.toByteArray()
        }
    }
}
