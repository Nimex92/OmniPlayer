package dev.nimex.omniplayer.playback

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.nimex.omniplayer.api.OmniApi
import dev.nimex.omniplayer.api.PlaybackState
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.data.OmniDatabase
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class PlaybackSyncTest {
    private lateinit var server: MockWebServer
    private lateinit var db: OmniDatabase
    private lateinit var net: FakeConnectivity
    private lateinit var sync: PlaybackSync
    private var now = 5_000L
    private var hasAccount = true

    @Before fun setUp() {
        server = MockWebServer().also { it.start() }
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, OmniDatabase::class.java).allowMainThreadQueries().build()
        net = FakeConnectivity(true)
        val http = OkHttpClient.Builder().readTimeout(5, TimeUnit.SECONDS).build()
        sync = PlaybackSync(OmniApi(server.url("/"), http, { "tok" }), db.playback(), net, { now }, { hasAccount })
    }

    @After fun tearDown() {
        db.close()
        server.shutdown()
    }

    private fun track(id: String) = Track(id, "T$id", "A", "B", "b", "a")

    private fun local(vararg ids: String, index: Int = 0, positionMs: Long = 0) = PlaybackState(
        trackIds = ids.toList(),
        tracks = ids.map(::track),
        order = ids.indices.toList(),
        index = index,
        positionMs = positionMs,
        shuffle = false,
        repeat = "off",
        device = "OmniPlayer en Pixel",
    )

    private fun serverState(updatedAt: Long, vararg ids: String) {
        val tracks = ids.joinToString(",") {
            """{"id":"$it","title":"T$it","artist":"A","album":"B","albumId":"b","artistId":"a"}"""
        }
        val order = ids.indices.joinToString(",")
        server.enqueue(
            MockResponse().setHeader("Content-Type", "application/json").setBody(
                """{"playback":{"tracks":[$tracks],"order":[$order],"index":0,"positionMs":1234,
                "shuffle":false,"repeat":"all","device":"Chrome en Linux","updatedAt":$updatedAt}}""",
            ),
        )
    }

    private fun noContent() = server.enqueue(MockResponse().setResponseCode(204))
    private fun take() = server.takeRequest(1, TimeUnit.SECONDS)!!

    @Test fun siSuenaAlgoRestoreOnOpenNoTocaNada() = runBlocking {
        assertNull(sync.restoreOnOpen(isPlaying = true))
        assertEquals(0, server.requestCount)
    }

    @Test fun conRedRestoreOnOpenTraeLaDelServidorYApuntaSuUpdatedAt() = runBlocking {
        serverState(100, "s1", "s2")
        val s = sync.restoreOnOpen(isPlaying = false)!!
        assertEquals(listOf("s1", "s2"), s.tracks!!.map { it.id })
        assertEquals(1234L, s.positionMs)
        assertEquals("/api/v1/me/playback", take().path)
        assertEquals(100L, sync.lastServerUpdatedAt())
        // Queda guardada en local para cuando no haya red.
        net.online.value = false
        assertEquals(listOf("s1", "s2"), sync.restoreOnOpen(false)!!.tracks!!.map { it.id })
    }

    @Test fun sinRedRestoreOnOpenDevuelveLaLocal() = runBlocking {
        net.online.value = false
        sync.save(local("l1", "l2", index = 1, positionMs = 42))
        val s = sync.restoreOnOpen(isPlaying = false)!!
        assertEquals(listOf("l1", "l2"), s.tracks!!.map { it.id })
        assertEquals(1, s.index)
        assertEquals(42L, s.positionMs)
        assertEquals(0, server.requestCount)
    }

    @Test fun siElServidorNoRespondeRestoreOnOpenDevuelveLaLocal() = runBlocking {
        net.online.value = false
        sync.save(local("l1"))
        net.online.value = true
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        assertEquals(listOf("l1"), sync.restoreOnOpen(false)!!.tracks!!.map { it.id })
    }

    @Test fun conRedSaveHacePutConTrackIdsYSinTracks() = runBlocking {
        noContent()
        sync.save(local("l1", "l2"))
        val r = take()
        assertEquals("PUT", r.method)
        assertEquals("/api/v1/me/playback", r.path)
        val b = Json.parseToJsonElement(r.body.readUtf8()).jsonObject
        assertEquals(listOf("l1", "l2"), b["trackIds"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertFalse(b.containsKey("tracks"))
        assertFalse(b.containsKey("updatedAt"))
    }

    @Test fun trasUnTramoSinRedSiElServidorCambioNoSeSube() = runBlocking {
        serverState(100, "s1")
        sync.restoreOnOpen(false)
        net.online.value = false
        sync.save(local("l1"))
        net.online.value = true
        serverState(200, "w1") // alguien escuchó en la web mientras tanto
        sync.save(local("l1", positionMs = 9_000))

        assertEquals(2, server.requestCount)
        take()
        assertEquals("GET", take().method)
        // Gana la web: lo del móvil se queda en local.
        net.online.value = false
        assertEquals(9_000L, sync.restoreOnOpen(false)!!.positionMs)
        assertEquals(200L, sync.lastServerUpdatedAt())
    }

    @Test fun trasUnTramoSinRedSiElServidorNoCambioSeSube() = runBlocking {
        serverState(100, "s1")
        sync.restoreOnOpen(false)
        net.online.value = false
        sync.save(local("l1"))
        net.online.value = true
        serverState(100, "s1")
        noContent()
        sync.save(local("l1", positionMs = 9_000))

        assertEquals(3, server.requestCount)
        take()
        assertEquals("GET", take().method)
        val put = take()
        assertEquals("PUT", put.method)
        assertEquals(9_000L, Json.parseToJsonElement(put.body.readUtf8()).jsonObject["positionMs"]!!.jsonPrimitive.long)
    }

    @Test fun siLoUltimoDelServidorLoEscribioElMovilTambienSeSubeTrasElTramoSinRed() = runBlocking {
        noContent()
        sync.save(local("l1", "l2", index = 1, positionMs = 3_000)) // PUT con red; el servidor pone su updatedAt
        net.online.value = false
        sync.save(local("l2", positionMs = 7_000))
        net.online.value = true
        // El servidor sigue teniendo justo lo que mandó el móvil (con su propio updatedAt, que el móvil no leyó).
        server.enqueue(
            MockResponse().setHeader("Content-Type", "application/json").setBody(
                """{"playback":{"tracks":[{"id":"l1","title":"T","artist":"A","album":"B","albumId":"b","artistId":"a"},
                {"id":"l2","title":"T","artist":"A","album":"B","albumId":"b","artistId":"a"}],"order":[0,1],"index":1,
                "positionMs":3000,"shuffle":false,"repeat":"off","device":"OmniPlayer en Pixel","updatedAt":777}}""",
            ),
        )
        noContent()
        sync.syncPending()
        assertEquals(3, server.requestCount)
        take(); take()
        assertEquals("PUT", take().method)
    }

    @Test fun syncPendingSinTramoSinRedNoHaceNada() = runBlocking {
        noContent()
        sync.save(local("l1"))
        sync.syncPending()
        assertEquals(1, server.requestCount)
    }

    @Test fun resumeStateEligeLaMasReciente() = runBlocking {
        // Local guardada a los 5 s sin red; el servidor tiene algo de los 9 s.
        net.online.value = false
        now = 5_000
        sync.save(local("l1"))
        net.online.value = true
        serverState(9_000, "s1")
        assertEquals("s1", sync.resumeState()!!.tracks!!.single().id)
    }

    @Test fun resumeStateEligeLaLocalSiEsMasNueva() = runBlocking {
        net.online.value = false
        now = 5_000
        sync.save(local("l1"))
        net.online.value = true
        serverState(3_000, "s1")
        assertEquals("l1", sync.resumeState()!!.tracks!!.single().id)
    }

    @Test fun resumeStateSinRedDevuelveLaLocal() = runBlocking {
        net.online.value = false
        sync.save(local("l1"))
        assertEquals("l1", sync.resumeState()!!.tracks!!.single().id)
        assertEquals(0, server.requestCount)
    }

    @Test fun capQueueDejaUnaVentanaDeMilAlrededorDeLaQueSuena() {
        val ids = (0 until 1500).map { "t$it" }
        val s = PlaybackState(trackIds = ids, tracks = null, order = ids.indices.toList(), index = 1200,
            positionMs = 0, shuffle = false, repeat = "off")
        val c = capQueue(s)
        assertEquals(1000, c.trackIds!!.size)
        assertEquals("t500", c.trackIds!!.first())
        assertEquals("t1200", c.trackIds!![c.order[c.index]])
    }

    @Test fun trasCerrarSesionSaveNoEscribeNada() = runBlocking {
        sync.reset()
        hasAccount = false
        sync.save(local("viejo1", "viejo2"))
        assertNull(db.playback().load())
        assertEquals(0, server.requestCount)
        net.online.value = false
        assertNull(sync.restoreOnOpen(false))
    }
}
