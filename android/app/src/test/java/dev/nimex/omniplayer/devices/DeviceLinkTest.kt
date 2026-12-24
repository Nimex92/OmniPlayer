package dev.nimex.omniplayer.devices

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import dev.nimex.omniplayer.api.PlaybackState
import dev.nimex.omniplayer.playback.FakeConnectivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class DeviceLinkTest {
    @get:Rule val tmp = TemporaryFolder()

    /** Una conexión vista desde el servidor. */
    private class ServerSide : WebSocketListener() {
        val messages = LinkedBlockingQueue<JsonObject>()
        val closes = LinkedBlockingQueue<Int>()
        @Volatile lateinit var ws: WebSocket
        val opened = java.util.concurrent.CountDownLatch(1)

        override fun onOpen(webSocket: WebSocket, response: Response) {
            ws = webSocket
            opened.countDown()
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            messages.add(Json.parseToJsonElement(text).jsonObject)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            closes.add(code)
            webSocket.close(1000, null)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            closes.add(-1)
        }

        fun next(): JsonObject = messages.poll(5, TimeUnit.SECONDS) ?: throw AssertionError("no ha llegado ningún mensaje")
        fun send(text: String) = ws.send(text)
        fun awaitOpen() = assertTrue("abierta", opened.await(5, TimeUnit.SECONDS))
        fun awaitClose(): Int = closes.poll(5, TimeUnit.SECONDS) ?: error("el servidor no ha visto el cierre")
    }

    private class FakeExecutor : DeviceExecutor {
        val calls = CopyOnWriteArrayList<String>()
        val commands = CopyOnWriteArrayList<RemoteCommand>()
        val takeovers = CopyOnWriteArrayList<Pair<PlaybackState?, Boolean>>()
        val restored = CopyOnWriteArrayList<PlaybackState>()
        override fun run(command: RemoteCommand) { commands += command; calls += "run" }
        override fun takeover(playback: PlaybackState?, play: Boolean) { takeovers += playback to play; calls += "takeover" }
        override fun restorePaused(playback: PlaybackState) { restored += playback; calls += "restorePaused" }
        override fun otherIsActive() { calls += "otherIsActive" }
    }

    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope
    private lateinit var net: FakeConnectivity
    private lateinit var identity: DeviceIdentity
    private lateinit var link: DeviceLink
    private val loggedIn = MutableStateFlow(true)
    private val executor = FakeExecutor()
    @Volatile private var now = 1_000_000L

    @Before fun setUp() {
        server = MockWebServer().also { it.start() }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        net = FakeConnectivity(true)
        val store = PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "device.preferences_pb") }
        identity = DeviceIdentity(store) { "Xiaomi 14T" }
        link = DeviceLink(
            http = OkHttpClient(), baseUrl = { server.url("/") }, token = { "tok" }, identity = identity,
            connectivity = net, loggedIn = loggedIn, scope = scope, clock = { now }, main = UnconfinedTestDispatcher(),
        )
        link.executor = executor
        link.start()
    }

    @After fun tearDown() {
        scope.cancel()
        server.shutdown()
    }

    private fun upgrade(): ServerSide = ServerSide().also { server.enqueue(MockResponse().withWebSocketUpgrade(it)) }

    /** Espera (hasta 5 s) a que se cumpla. */
    private fun until(what: String, check: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!check()) {
            if (System.currentTimeMillis() > end) throw AssertionError("no ha pasado: $what")
            Thread.sleep(10)
        }
    }

    /** Abre en primer plano y se come el `hello`. */
    private fun open(): ServerSide {
        val side = upgrade()
        link.setForeground(true)
        side.awaitOpen()
        assertEquals("hello", side.next()["type"]?.jsonPrimitive?.content)
        until("abierta") { link.state.value.status == LinkStatus.OPEN }
        return side
    }

    private val selfId get() = runBlocking { identity.info().id }
    private val other = """{"id":"3f1c2a9e-0000-4000-8000-000000000001","name":"Chrome en Linux","kind":"computer"}"""
    private val pausedState = DeviceState(listOf("t1"), listOf(0), 0, 1000, playing = false, shuffle = false, repeat = "off", volume = 1f)

    private fun JsonObject.type() = this["type"]?.jsonPrimitive?.content

    @Test fun conectaSoloEnPrimerPlanoOSonando() {
        Thread.sleep(300)
        assertEquals(0, server.requestCount)

        val first = upgrade()
        link.setForeground(true)
        val request = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("Bearer tok", request.getHeader("Authorization"))
        assertEquals("/api/v1/devices/socket", request.path)
        first.awaitOpen()
        val hello = first.next()
        assertEquals("hello", hello.type())
        val device = hello["device"]!!.jsonObject
        assertEquals("phone", device["kind"]?.jsonPrimitive?.content)
        assertEquals("Xiaomi 14T", device["name"]?.jsonPrimitive?.content)
        assertEquals(selfId, device["id"]?.jsonPrimitive?.content)

        link.setForeground(false)
        first.awaitClose()
        until("cerrada") { link.state.value == DevicesState() }

        val second = upgrade()
        link.setPlaying(true)
        second.awaitOpen()
        assertEquals("hello", second.next().type())
        assertEquals(2, server.requestCount)
    }

    @Test fun sinRedNoConecta() {
        net.online.value = false
        link.setForeground(true)
        Thread.sleep(300)
        assertEquals(0, server.requestCount)

        val side = upgrade()
        net.online.value = true
        side.awaitOpen()
        assertEquals("hello", side.next().type())
    }

    @Test fun contestaPong() {
        val side = open()
        side.send("""{"type":"ping"}""")
        assertEquals(JsonObject(mapOf("type" to kotlinx.serialization.json.JsonPrimitive("pong"))), side.next())
    }

    @Test fun alReconectarElHelloLlevaElMismoConn() {
        val first = upgrade()
        link.setForeground(true)
        first.awaitOpen()
        val conn = first.next()["conn"]?.jsonPrimitive?.content
        assertNotNull(conn)

        val second = upgrade()
        first.ws.close(4002, null)
        second.awaitOpen()
        val hello = second.next()
        assertEquals("hello", hello.type())
        assertEquals(conn, hello["conn"]?.jsonPrimitive?.content)
        assertEquals(selfId, hello["device"]!!.jsonObject["id"]?.jsonPrimitive?.content)
    }

    @Test fun otroActivoPasaAMandoYCallaEsteMovil() {
        val side = open()
        side.send("""{"type":"devices","devices":[$other],"activeId":"3f1c2a9e-0000-4000-8000-000000000001","here":false}""")
        until("mando") { link.state.value.remote?.name == "Chrome en Linux" }
        until("callado") { "otherIsActive" in executor.calls }

        side.send(
            """{"type":"state","deviceId":"3f1c2a9e-0000-4000-8000-000000000001","state":{"track":null,"index":3,"length":9,""" +
                """"positionMs":42000,"playing":true,"shuffle":false,"repeat":"off","volume":0.8}}""",
        )
        until("estado del otro") { link.state.value.remote?.state?.positionMs == 42000L }
        assertEquals(9, link.state.value.remote?.state?.length)
    }

    @Test fun esteActivoNoEsMando() {
        val side = open()
        side.send("""{"type":"devices","devices":[],"activeId":"$selfId","here":true}""")
        until("activo") { link.state.value.activeId == selfId }
        assertNull(link.state.value.remote)
        assertFalse("otherIsActive" in executor.calls)
    }

    @Test fun alCortarseVuelveAComoSinRed() {
        val side = open()
        side.send("""{"type":"devices","devices":[$other],"activeId":"3f1c2a9e-0000-4000-8000-000000000001","here":false}""")
        until("mando") { link.state.value.remote != null }
        side.ws.close(1001, null)
        until("como sin red") { link.state.value == DevicesState() }
    }

    @Test fun ordenesTraspasoYFinLleganAlEjecutor() {
        val side = open()
        val pb = """{"tracks":[],"order":[],"index":0,"positionMs":42000,"shuffle":false,"repeat":"off"}"""
        side.send("""{"type":"command","command":{"kind":"next"}}""")
        side.send("""{"type":"takeover","playback":$pb,"play":true}""")
        side.send("""{"type":"ended","playback":$pb}""")
        until("tres llamadas") { executor.calls.size == 3 }
        assertEquals(listOf("run", "takeover", "restorePaused"), executor.calls.toList())
        assertEquals(RemoteCommand.Next, executor.commands.single())
        assertEquals(42000L, executor.takeovers.single().first?.positionMs)
        assertTrue(executor.takeovers.single().second)
        assertEquals(42000L, executor.restored.single().positionMs)
    }

    @Test fun publicarSoloSiEsElActivoOSuena() {
        val side = open()
        side.send("""{"type":"devices","devices":[],"activeId":null,"here":false}""")
        until("sin activo") { link.state.value.status == LinkStatus.OPEN }
        link.publish(pausedState)
        link.progress(5000, true)
        link.publish(pausedState.copy(playing = true))
        val sent = side.next()
        assertEquals("state", sent.type())
        assertEquals("true", sent["state"]!!.jsonObject["playing"]?.jsonPrimitive?.content)

        side.send("""{"type":"devices","devices":[],"activeId":"$selfId","here":true}""")
        until("activo") { link.state.value.here }
        link.progress(6000, true)
        val progress = side.next()
        assertEquals("progress", progress.type())
        assertEquals("6000", progress["positionMs"]?.jsonPrimitive?.content)
        link.publish(pausedState)
        assertEquals("false", side.next()["state"]!!.jsonObject["playing"]?.jsonPrimitive?.content)
    }

    @Test fun alEmpezarASonarSinConexionReclamaNadaMasConectar() {
        // Play desde los auriculares con la app cerrada: lo publicado se guarda y sale justo tras el `hello`.
        link.publish(pausedState.copy(playing = true))
        val side = upgrade()
        link.setPlaying(true)
        side.awaitOpen()
        assertEquals("hello", side.next().type())
        val claim = side.next()
        assertEquals("state", claim.type())
        assertEquals("true", claim["state"]!!.jsonObject["playing"]?.jsonPrimitive?.content)

        // El `devices` que el servidor mandó por el `hello` (antes de ver el `state`) no calla este móvil.
        side.send("""{"type":"devices","devices":[$other],"activeId":"3f1c2a9e-0000-4000-8000-000000000001","here":false}""")
        side.send("""{"type":"devices","devices":[],"activeId":"$selfId","here":true}""")
        until("activo") { link.state.value.here }
        assertFalse("otherIsActive" in executor.calls)

        // Después, otro que empieza a sonar sí lo calla.
        side.send("""{"type":"devices","devices":[$other],"activeId":"3f1c2a9e-0000-4000-8000-000000000001","here":false}""")
        until("callado") { "otherIsActive" in executor.calls }
    }

    @Test fun enPausaNoReclamaAlConectar() {
        link.publish(pausedState)
        val side = open()
        side.send("""{"type":"devices","devices":[$other],"activeId":"3f1c2a9e-0000-4000-8000-000000000001","here":false}""")
        until("callado") { "otherIsActive" in executor.calls }
        assertNull("en pausa no se manda nada", side.messages.poll(200, TimeUnit.MILLISECONDS))
    }

    @Test fun playEnLaPantallaDeBloqueoSiendoMandoNoSeCallaConUnDevicesViejo() {
        val side = open()
        side.send("""{"type":"devices","devices":[$other],"activeId":"3f1c2a9e-0000-4000-8000-000000000001","here":false}""")
        until("mando") { "otherIsActive" in executor.calls }
        val before = executor.calls.size

        link.publish(pausedState.copy(playing = true))
        assertEquals("state", side.next().type())
        // Un `devices` que salió antes de que el servidor viera el `state` (p. ej. un cambio de nombre).
        side.send("""{"type":"devices","devices":[$other],"activeId":"3f1c2a9e-0000-4000-8000-000000000001","here":false}""")
        side.send("""{"type":"devices","devices":[],"activeId":"$selfId","here":true}""")
        until("activo") { link.state.value.here }
        assertEquals(before, executor.calls.size)
        assertNull(link.state.value.remote)
    }

    /** Mando con otro activo; devuelve cuántas veces se ha llamado ya a `otherIsActive`. */
    private fun controllerThenClaim(side: ServerSide): Int {
        side.send("""{"type":"devices","devices":[$other],"activeId":"3f1c2a9e-0000-4000-8000-000000000001","here":false}""")
        until("mando") { "otherIsActive" in executor.calls }
        val before = executor.calls.count { it == "otherIsActive" }
        link.publish(pausedState.copy(playing = true))
        assertEquals("state", side.next().type())
        return before
    }

    @Test fun unErrorDelServidorAcabaLaReclamacion() {
        val side = open()
        val before = controllerThenClaim(side)
        side.send("""{"type":"error","message":"Mensaje no válido."}""")
        side.send("""{"type":"devices","devices":[$other],"activeId":"3f1c2a9e-0000-4000-8000-000000000001","here":false}""")
        until("callado otra vez") { executor.calls.count { it == "otherIsActive" } == before + 1 }
    }

    @Test fun unaReclamacionSinRespuestaCaduca() {
        val side = open()
        val before = controllerThenClaim(side)
        now += CLAIM_EXPIRY_MS + 1
        side.send("""{"type":"devices","devices":[$other],"activeId":"3f1c2a9e-0000-4000-8000-000000000001","here":false}""")
        until("callado otra vez") { executor.calls.count { it == "otherIsActive" } == before + 1 }
        assertNotNull(link.state.value.remote)
    }

    @Test fun siendoYaElActivoPublicarNoReclama() {
        val side = open()
        side.send("""{"type":"devices","devices":[],"activeId":"$selfId","here":true}""")
        until("activo") { link.state.value.here }
        link.publish(pausedState.copy(playing = true))
        assertEquals("state", side.next().type())
        // Otro empieza a sonar: el servidor no manda nada a este antes, así que no hay nada viejo que ignorar.
        side.send("""{"type":"devices","devices":[$other],"activeId":"3f1c2a9e-0000-4000-8000-000000000001","here":false}""")
        until("callado") { "otherIsActive" in executor.calls }
    }

    @Test fun cambiarNombreLoManda() {
        val side = open()
        assertTrue(runBlocking { link.rename("Coche") })
        assertEquals(Json.parseToJsonElement("""{"type":"rename","name":"Coche"}"""), side.next())
        assertEquals("Coche", runBlocking { identity.info().name })

        assertFalse(runBlocking { link.rename(" ") })
        link.transfer("3f1c2a9e-0000-4000-8000-000000000001")
        assertEquals("transfer", side.next().type())
        assertEquals("Coche", runBlocking { identity.info().name })
    }

    @Test fun mandaOrdenes() {
        val side = open()
        link.send(Command.Seek(90_000))
        assertEquals(
            Json.parseToJsonElement("""{"type":"command","command":{"kind":"seek","positionMs":90000}}"""),
            side.next(),
        )
    }

    @Test fun cerrarSesionCierraYVacia() {
        val side = open()
        side.send("""{"type":"devices","devices":[$other],"activeId":"3f1c2a9e-0000-4000-8000-000000000001","here":false}""")
        until("mando") { link.state.value.remote != null }
        runBlocking { link.reset() }
        assertEquals(DevicesState(), link.state.value)
        side.awaitClose()
        upgrade()
        Thread.sleep(1_500)
        assertEquals(1, server.requestCount)
        assertEquals(DevicesState(), link.state.value)
    }

    @Test fun conUnaSesionNuevaVuelveAConectar() {
        open()
        runBlocking { link.reset() }
        loggedIn.value = false
        Thread.sleep(200) // cerrar sesión y volver a entrar nunca es instantáneo (el login va por la red)
        val side = upgrade()
        loggedIn.value = true
        side.awaitOpen()
        assertEquals("hello", side.next().type())
    }

    @Test fun con4401NoReintenta() {
        val side = open()
        side.ws.close(4401, null)
        side.awaitClose()
        upgrade()
        Thread.sleep(1_500)
        assertEquals(1, server.requestCount)
        assertEquals(DevicesState(), link.state.value)
    }

    /** Un DataStore que falla (disco lleno, archivo ilegible) las [failures] primeras veces y luego va bien. */
    private class FlakyStore(private val real: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>, var failures: Int) :
        androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences> {
        override val data = kotlinx.coroutines.flow.flow {
            if (failures > 0) {
                failures--
                throw java.io.IOException("disco roto")
            }
            emitAll(real.data)
        }
        override suspend fun updateData(
            transform: suspend (t: androidx.datastore.preferences.core.Preferences) -> androidx.datastore.preferences.core.Preferences,
        ): androidx.datastore.preferences.core.Preferences {
            if (failures > 0) {
                failures--
                throw java.io.IOException("disco roto")
            }
            return real.updateData(transform)
        }
    }

    private fun linkWith(store: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>): DeviceLink =
        DeviceLink(
            http = OkHttpClient(), baseUrl = { server.url("/") }, token = { "tok" }, identity = DeviceIdentity(store) { "Xiaomi 14T" },
            connectivity = net, loggedIn = loggedIn, scope = scope, clock = { now }, main = UnconfinedTestDispatcher(),
        )

    @Test fun unFalloAlLeerLaIdentidadReintentaEnVezDeTumbarLaApp() {
        link.setForeground(false)
        val real = PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "otro.preferences_pb") }
        val flaky = linkWith(FlakyStore(real, failures = 1))
        flaky.start()
        val first = upgrade()
        val second = upgrade()
        flaky.setForeground(true)
        first.awaitOpen()
        first.awaitClose()
        second.awaitOpen()
        assertEquals("hello", second.next().type())
        until("abierta") { flaky.state.value.status == LinkStatus.OPEN }
    }

    @Test fun unFalloAlGuardarElNombreDevuelveFalse() = runBlocking {
        val real = PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "otro.preferences_pb") }
        val flaky = linkWith(FlakyStore(real, failures = 1))
        assertFalse(flaky.rename("Coche"))
        assertTrue(flaky.rename("Coche"))
    }

    @Test fun unaPausaNoCierraLaConexionMientrasVivaElServicio() {
        val side = upgrade()
        link.setPlaying(true)
        side.awaitOpen()
        assertEquals("hello", side.next().type())
        // Pausado desde el PC: sigue en la lista para que un «reproducir» de allí suene aquí.
        link.setPlaying(false)
        Thread.sleep(500)
        assertNull("sigue abierta", side.closes.poll())
        assertEquals(LinkStatus.OPEN, link.state.value.status)
        // Se cierra el servicio de reproducción: se acaba.
        link.serviceStopped()
        side.awaitClose()
    }
}
