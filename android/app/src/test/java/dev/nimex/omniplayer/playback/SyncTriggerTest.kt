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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class SyncTriggerTest {
    private lateinit var server: MockWebServer
    private lateinit var db: OmniDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var reporter: PlayReporter
    private val net = FakeConnectivity(true)
    private val ready = MutableStateFlow(false)
    private val loggedIn = MutableStateFlow(false)

    @Before fun setUp() {
        server = MockWebServer().also { it.start() }
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, OmniDatabase::class.java).allowMainThreadQueries().build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val api = OmniApi(server.url("/"), OkHttpClient(), { "tok" })
        reporter = PlayReporter(api, db.pendingPlays(), net, { 0L }, { "nuevo" }, scope)
        runBlocking { db.pendingPlays().upsert(PendingPlayEntity("cp-1", "t1", 1_000, "android", 5_000, true, null)) }
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody("""{"id":1}"""))
    }

    @After fun tearDown() {
        scope.cancel()
        db.close()
        server.shutdown()
    }

    private suspend fun waitUntilSent() = withTimeout(5_000) {
        while (db.pendingPlays().unsent().isNotEmpty()) delay(20)
    }

    @Test fun sinSesionNoSeMandaYAlIniciarlaConRedSi() = runBlocking {
        scope.launchSyncWhenOnline(ready, net.online, loggedIn) { reporter.flush() }
        ready.value = true
        delay(300)
        assertEquals(0, server.requestCount)
        assertEquals(1, db.pendingPlays().unsent().size)

        loggedIn.value = true
        waitUntilSent()
        val r = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals("cp-1", Json.parseToJsonElement(r.body.readUtf8()).jsonObject["clientPlayId"]!!.jsonPrimitive.content)
    }

    @Test fun conRedYSesionNoSeIntentaHastaQueLaSesionEsteCargada() = runBlocking {
        loggedIn.value = true
        scope.launchSyncWhenOnline(ready, net.online, loggedIn) { reporter.flush() }
        delay(300)
        assertEquals(0, server.requestCount)
        ready.value = true
        waitUntilSent()
        assertEquals(1, server.requestCount)
    }

    @Test fun alVolverLaRedConSesionSeManda() = runBlocking {
        net.online.value = false
        ready.value = true
        loggedIn.value = true
        scope.launchSyncWhenOnline(ready, net.online, loggedIn) { reporter.flush() }
        delay(300)
        assertEquals(0, server.requestCount)
        net.online.value = true
        waitUntilSent()
        assertEquals(1, server.requestCount)
    }
}
