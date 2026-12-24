package dev.nimex.omniplayer.playback

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.nimex.omniplayer.api.OmniApi
import dev.nimex.omniplayer.data.OmniDatabase
import dev.nimex.omniplayer.data.PendingPlayEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class PlayReporterTest {
    private lateinit var server: MockWebServer
    private lateinit var db: OmniDatabase
    private lateinit var net: FakeConnectivity
    private lateinit var scope: CoroutineScope
    private lateinit var reporter: PlayReporter
    private var now = 1_000L
    private var seq = 0
    private var hasAccount = true

    @Before fun setUp() {
        server = MockWebServer().also { it.start() }
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, OmniDatabase::class.java).allowMainThreadQueries().build()
        net = FakeConnectivity(true)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val http = OkHttpClient.Builder().readTimeout(5, TimeUnit.SECONDS).build()
        val api = OmniApi(server.url("/"), http, { "tok" })
        reporter = PlayReporter(api, db.pendingPlays(), net, { now }, { "cp-${++seq}" }, scope, { hasAccount })
    }

    @After fun tearDown() {
        scope.cancel()
        db.close()
        server.shutdown()
    }

    private fun ok(body: String) = server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(body))
    private fun body(r: RecordedRequest) = Json.parseToJsonElement(r.body.readUtf8()).jsonObject
    private fun take() = server.takeRequest(1, TimeUnit.SECONDS)!!

    @Test fun conRedAbreConStartPlayYCierraConUpdatePlay() = runBlocking {
        ok("""{"id":7}""")
        server.enqueue(MockResponse().setResponseCode(204))
        reporter.started("t1", "android")
        now = 31_000
        reporter.finished(30_000, true)
        reporter.awaitIdle()

        assertEquals(2, server.requestCount)
        val start = take()
        assertEquals("POST", start.method)
        assertEquals("/api/v1/plays", start.path)
        val b = body(start)
        assertEquals("t1", b["trackId"]!!.jsonPrimitive.content)
        assertEquals(1_000L, b["startedAt"]!!.jsonPrimitive.long)
        assertEquals("android", b["client"]!!.jsonPrimitive.content)
        assertEquals("cp-1", b["clientPlayId"]!!.jsonPrimitive.content)
        val end = take()
        assertEquals("PATCH", end.method)
        assertEquals("/api/v1/plays/7", end.path)
        val e = body(end)
        assertEquals(30_000L, e["msPlayed"]!!.jsonPrimitive.long)
        assertEquals(true, e["completed"]!!.jsonPrimitive.boolean)
        assertTrue(db.pendingPlays().unsent().isEmpty())
    }

    @Test fun sinRedNadaALaRedYQuedaUnaPendiente() = runBlocking {
        net.online.value = false
        reporter.started("t1", "android")
        reporter.progressed(10_000)
        reporter.finished(20_000, false)
        reporter.awaitIdle()

        assertEquals(0, server.requestCount)
        val pending = db.pendingPlays().unsent()
        assertEquals(1, pending.size)
        with(pending.single()) {
            assertEquals("cp-1", clientPlayId)
            assertEquals("t1", trackId)
            assertEquals(1_000L, startedAt)
            assertEquals(20_000L, msPlayed)
            assertEquals(false, completed)
        }
    }

    @Test fun flushConRedMandaUnStartPlayCompletoYBorraLaPendiente() = runBlocking {
        net.online.value = false
        reporter.started("t1", "android")
        reporter.finished(180_000, true)
        reporter.awaitIdle()

        net.online.value = true
        ok("""{"id":9}""")
        reporter.flush()

        assertEquals(1, server.requestCount)
        val r = take()
        assertEquals("POST", r.method)
        val b = body(r)
        assertEquals("cp-1", b["clientPlayId"]!!.jsonPrimitive.content)
        assertEquals(180_000L, b["msPlayed"]!!.jsonPrimitive.long)
        assertEquals(true, b["completed"]!!.jsonPrimitive.boolean)
        assertEquals(1_000L, b["startedAt"]!!.jsonPrimitive.long)
        assertTrue(db.pendingPlays().unsent().isEmpty())
    }

    @Test fun siLaRespuestaSeCortaLaPendienteSigueYElReintentoUsaElMismoId() = runBlocking {
        net.online.value = false
        reporter.started("t1", "android")
        reporter.finished(5_000, false)
        reporter.awaitIdle()
        net.online.value = true

        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        reporter.flush()
        assertEquals(1, db.pendingPlays().unsent().size)

        ok("""{"id":9}""")
        reporter.flush()
        assertEquals(2, server.requestCount)
        assertEquals("cp-1", body(take())["clientPlayId"]!!.jsonPrimitive.content)
        assertEquals("cp-1", body(take())["clientPlayId"]!!.jsonPrimitive.content)
        assertTrue(db.pendingPlays().unsent().isEmpty())
    }

    @Test fun un401NoRompeNadaYLaEscuchaQuedaPendiente() = runBlocking {
        val unauthorized = MockResponse().setResponseCode(401).setBody("""{"error":"Sesión caducada"}""")
        server.enqueue(unauthorized)
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"Sesión caducada"}"""))
        reporter.started("t1", "android")
        reporter.finished(60_000, true)
        reporter.awaitIdle()

        val pending = db.pendingPlays().unsent().single()
        assertEquals("cp-1", pending.clientPlayId)
        assertEquals(60_000L, pending.msPlayed)
        assertEquals(true, pending.completed)
    }

    @Test fun siFallaElCierreQuedaPendienteConLoEscuchado() = runBlocking {
        ok("""{"id":7}""")
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(MockResponse().setResponseCode(503))
        reporter.started("t1", "android")
        reporter.finished(90_000, true)
        reporter.awaitIdle()

        val pending = db.pendingPlays().unsent().single()
        assertEquals("cp-1", pending.clientPlayId)
        assertEquals(90_000L, pending.msPlayed)
    }

    @Test fun empezarOtraCierraLaAnteriorSinCompletar() = runBlocking {
        net.online.value = false
        reporter.started("t1", "android")
        reporter.progressed(4_000)
        reporter.started("t2", "android")
        reporter.awaitIdle()

        val pending = db.pendingPlays().unsent().associateBy { it.clientPlayId }
        assertEquals(4_000L, pending["cp-1"]!!.msPlayed)
        assertEquals(false, pending["cp-1"]!!.completed)
        assertEquals("t2", pending["cp-2"]!!.trackId)
    }

    @Test fun flushNoMandaLaEscuchaQueSigueSonando() = runBlocking {
        net.online.value = false
        reporter.started("t1", "android")
        reporter.awaitIdle()
        net.online.value = true
        reporter.flush()
        assertEquals(0, server.requestCount)
    }

    @Test fun sinCuentaLosAvisosSeIgnoran() = runBlocking {
        hasAccount = false
        reporter.started("t1", "android")
        reporter.progressed(1_000)
        reporter.finished(2_000, true)
        reporter.awaitIdle()
        assertEquals(0, server.requestCount)
        assertTrue(db.pendingPlays().unsent().isEmpty())
    }

    @Test fun flushNoBorraUnaPendienteQueCambioMientrasSeMandaba() = runBlocking {
        db.pendingPlays().upsert(PendingPlayEntity("cp-x", "t1", 1_000, "android", 5_000, false, null))
        var first = true
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (first) {
                    first = false
                    // Mientras viaja la petición, la escucha se cierra con más tiempo.
                    runBlocking {
                        db.pendingPlays().upsert(PendingPlayEntity("cp-x", "t1", 1_000, "android", 9_000, true, null))
                    }
                }
                return MockResponse().setHeader("Content-Type", "application/json").setBody("""{"id":9}""")
            }
        }
        reporter.flush()
        val left = db.pendingPlays().unsent().single()
        assertEquals(9_000L, left.msPlayed)

        reporter.flush()
        take()
        val second = body(take())
        assertEquals("cp-x", second["clientPlayId"]!!.jsonPrimitive.content)
        assertEquals(9_000L, second["msPlayed"]!!.jsonPrimitive.long)
        assertTrue(db.pendingPlays().unsent().isEmpty())
    }
}
