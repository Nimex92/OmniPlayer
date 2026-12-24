package dev.nimex.omniplayer.api

import dev.nimex.omniplayer.BuildConfig
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class OmniApiTest {
    private lateinit var server: MockWebServer
    private var token: String? = null
    private lateinit var api: OmniApi

    @Before fun setUp() {
        server = MockWebServer().also { it.start() }
        api = OmniApi(server.url("/"), OkHttpClient(), { token })
    }

    @After fun tearDown() { server.shutdown() }

    private fun enqueue(body: String, code: Int = 200) {
        server.enqueue(MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body))
    }

    private val trackJson = """{"id":"t1","title":"T","artist":"A","album":"B","albumId":"b","artistId":"a",
        "trackNo":1,"discNo":null,"durationMs":1000,"codec":"flac","bitrate":900,"hasCover":true,
        "hasVideo":true,"videoSync":[{"atMs":0,"offsetMs":5}]}"""

    @Test fun loginEnviaCredencialesYDevuelveLaSesion() = runTest {
        enqueue("""{"token":"tok","user":{"id":"u","email":"a@b.c","name":"N","role":"admin"}}""")
        val s = api.login("a@b.c", "secreto")
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/api/v1/auth/login", req.path)
        val body = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
        assertEquals("a@b.c", body["email"]!!.jsonPrimitive.content)
        assertEquals("secreto", body["password"]!!.jsonPrimitive.content)
        assertEquals("tok", s.token)
        assertEquals("admin", s.user.role)
    }

    @Test fun conTokenLlevaBearerYUserAgent() = runTest {
        token = "abc"
        enqueue("""{"user":{"id":"u","email":"e","name":"N","role":"user"}}""")
        api.me()
        val req = server.takeRequest()
        assertEquals("Bearer abc", req.getHeader("Authorization"))
        assertEquals("OmniPlayer-Android/${BuildConfig.VERSION_NAME}", req.getHeader("User-Agent"))
    }

    @Test fun sinTokenNoLlevaAuthorization() = runTest {
        enqueue("""{"tracks":[]}""")
        api.mix()
        assertNull(server.takeRequest().getHeader("Authorization"))
    }

    @Test fun un401LanzaUnauthorizedException() = runTest {
        enqueue("""{"error":"Sesión caducada"}""", 401)
        try { api.me(); fail() } catch (e: UnauthorizedException) {
            assertEquals(401, e.status)
            assertEquals("Sesión caducada", e.message)
        }
    }

    @Test fun un500ConErrorLanzaApiException() = runTest {
        enqueue("""{"error":"x"}""", 500)
        try { api.mix(); fail() } catch (e: ApiException) {
            assertEquals(500, e.status)
            assertEquals("x", e.message)
        }
    }

    @Test fun errorSinJsonUsaMensajeGenerico() = runTest {
        enqueue("<html>", 502)
        try { api.mix(); fail() } catch (e: ApiException) {
            assertEquals(502, e.status)
            assertTrue(e.message!!.contains("502"))
        }
    }

    @Test fun likedTracksIgnoraCamposDesconocidos() = runTest {
        enqueue("""{"tracks":[$trackJson]}""")
        val t = api.likedTracks().single()
        assertEquals("t1", t.id)
        assertNull(t.discNo)
        assertEquals(1000L, t.durationMs)
        assertTrue(t.hasCover)
    }

    @Test fun playbackNuloDevuelveNull() = runTest {
        enqueue("""{"playback":null}""")
        assertNull(api.playback())
    }

    @Test fun playbackConEstado() = runTest {
        enqueue("""{"playback":{"tracks":[$trackJson],"order":[0],"index":0,"positionMs":5,"shuffle":false,"repeat":"off","device":null,"updatedAt":9}}""")
        val p = api.playback()!!
        assertEquals(1, p.tracks!!.size)
        assertEquals("off", p.repeat)
        assertEquals(9L, p.updatedAt)
    }

    @Test fun savePlaybackEnviaPutSinCamposDeLectura() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))
        api.savePlayback(PlaybackState(trackIds = listOf("a", "b"), order = listOf(1, 0), index = 0, positionMs = 10, shuffle = true, repeat = "all"))
        val req = server.takeRequest()
        assertEquals("PUT", req.method)
        assertEquals("/api/v1/me/playback", req.path)
        val body = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
        assertEquals(listOf("a", "b"), body["trackIds"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertTrue(body["shuffle"]!!.jsonPrimitive.boolean)
        assertFalse(body.containsKey("tracks"))
        assertFalse(body.containsKey("updatedAt"))
    }

    @Test fun startPlayEnviaLosSeisCampos() = runTest {
        enqueue("""{"id":42}""")
        val id = api.startPlay("t1", 1700000000000, "android", "cp-1", msPlayed = 1234, completed = true)
        assertEquals(42L, id)
        val req = server.takeRequest()
        assertEquals("/api/v1/plays", req.path)
        val body = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
        assertEquals(setOf("trackId", "startedAt", "client", "clientPlayId", "msPlayed", "completed"), body.keys)
        assertEquals(1700000000000, body["startedAt"]!!.jsonPrimitive.long)
        assertEquals("cp-1", body["clientPlayId"]!!.jsonPrimitive.content)
        assertEquals(1234L, body["msPlayed"]!!.jsonPrimitive.long)
        assertTrue(body["completed"]!!.jsonPrimitive.boolean)
    }

    @Test fun startPlayOmiteOpcionalesNulos() = runTest {
        enqueue("""{"id":1}""")
        api.startPlay("t1", 1, "android", "cp")
        val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals(setOf("trackId", "startedAt", "client", "clientPlayId"), body.keys)
    }

    @Test fun updatePlayHaceUnPatch() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))
        api.updatePlay(7, 3000, false)
        val req = server.takeRequest()
        assertEquals("PATCH", req.method)
        assertEquals("/api/v1/plays/7", req.path)
    }

    @Test fun streamUrlYCoverUrl() {
        assertEquals(server.url("/api/v1/tracks/ab/stream?quality=original"), api.streamUrl("ab", "original"))
        assertEquals(server.url("/api/v1/tracks/ab/cover"), api.coverUrl("ab"))
    }

    @Test fun likesYMeGusta() = runTest {
        enqueue("""{"trackIds":["a","b","a"]}""")
        assertEquals(setOf("a", "b"), api.likedIds())
        server.takeRequest()
        server.enqueue(MockResponse().setResponseCode(204))
        server.enqueue(MockResponse().setResponseCode(204))
        api.like("x"); api.unlike("x")
        val put = server.takeRequest(); val del = server.takeRequest()
        assertEquals("PUT", put.method); assertEquals("/api/v1/me/likes/x", put.path)
        assertEquals("DELETE", del.method)
    }

    @Test fun albumsPaginaConQuery() = runTest {
        enqueue("""{"items":[{"id":"a","title":"T","artist":"A","artistId":"x","year":null,"trackCount":3,"durationMs":9,"coverTrackId":null}],"total":1}""")
        val l = api.albums(20, 10, "recent")
        assertEquals("/api/v1/albums?offset=20&limit=10&sort=recent", server.takeRequest().path)
        assertEquals(1, l.size)
        assertNull(l[0].year)
    }

    @Test fun albumArtistaYDetalles() = runTest {
        enqueue("""{"album":{"id":"a","title":"T","artist":"A","artistId":"x","year":2001,"trackCount":1,"durationMs":9,"coverTrackId":"t1"},"tracks":[$trackJson]}""")
        val (al, tr) = api.album("a")
        assertEquals(2001, al.year); assertEquals(1, tr.size)
        enqueue("""{"artist":{"id":"x","name":"A","albumCount":1,"trackCount":1,"coverTrackId":null},"albums":[]}""")
        val (ar, albs) = api.artist("x")
        assertEquals("A", ar.name); assertTrue(albs.isEmpty())
        enqueue("""{"items":[{"id":"x","name":"A","albumCount":1,"trackCount":1,"coverTrackId":null}]}""")
        assertEquals(1, api.artists().size)
        enqueue("""{"tracks":[$trackJson]}""")
        assertEquals(1, api.artistTop("x").size)
    }

    @Test fun playlistsRecomendacionesBusquedaYRecientes() = runTest {
        enqueue("""{"items":[{"id":"p","name":"L","trackCount":1,"durationMs":5,"coverTrackIds":["t1"],"createdAt":1,"updatedAt":2}]}""")
        assertEquals("L", api.playlists().single().name)
        enqueue("""{"playlist":{"id":"p","name":"L","trackCount":1,"durationMs":5,"coverTrackIds":[],"createdAt":1,"updatedAt":2,"entries":[{"id":3,"track":$trackJson,"addedAt":4}]}}""")
        assertEquals(3L, api.playlist("p").entries.single().id)
        enqueue("""{"becauseYouListen":[{"artist":{"id":"x","name":"A","albumCount":1,"trackCount":1,"coverTrackId":null},"artists":[]}],"rediscover":[]}""")
        assertEquals(1, api.recommendations().becauseYouListen.size)
        enqueue("""{"artists":[],"albums":[],"tracks":[$trackJson]}""")
        assertEquals(1, api.search("ho la").tracks.size)
        enqueue("""{"albums":[]}""")
        assertTrue(api.recentAlbums().isEmpty())
        repeat(5) { server.takeRequest() }
    }

    @Test fun errorDeRedSigueSiendoIOException() = runTest {
        server.shutdown()
        try { api.mix(); fail() } catch (e: java.io.IOException) { /* esperado */ }
    }

    @Test fun elCuerpoSeLeeFueraDelHiloDelLlamador() {
        val seen = java.util.concurrent.atomic.AtomicReference<String>()
        val callerPool = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "llamador") }
        val ioPool = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "lectura-io") }
        val interceptor = okhttp3.Interceptor { chain ->
            val r = chain.proceed(chain.request())
            r.newBuilder().body(object : okhttp3.ResponseBody() {
                override fun contentType() = r.body!!.contentType()
                override fun contentLength() = r.body!!.contentLength()
                override fun source(): okio.BufferedSource {
                    seen.set(Thread.currentThread().name)
                    return r.body!!.source()
                }
            }).build()
        }
        val a = OmniApi(server.url("/"), OkHttpClient.Builder().addInterceptor(interceptor).build(), { null },
            ioPool.asCoroutineDispatcher())
        enqueue("""{"tracks":[]}""")
        try {
            kotlinx.coroutines.runBlocking(callerPool.asCoroutineDispatcher()) { a.mix() }
            assertTrue(seen.get(), seen.get().startsWith("lectura-io"))
        } finally { callerPool.shutdown(); ioPool.shutdown() }
    }

    @Test fun cancelarAntesDeLaRespuestaNoLanzaNiFuga() = runTest {
        server.enqueue(MockResponse().setBodyDelay(300, java.util.concurrent.TimeUnit.MILLISECONDS)
            .setHeader("Content-Type", "application/json").setBody("""{"tracks":[]}"""))
        val job = launch(kotlinx.coroutines.Dispatchers.Default) { api.mix() }
        server.takeRequest()
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
    }
}
