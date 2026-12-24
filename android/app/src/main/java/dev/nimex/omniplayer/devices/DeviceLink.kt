package dev.nimex.omniplayer.devices

import dev.nimex.omniplayer.api.PlaybackState
import dev.nimex.omniplayer.playback.Connectivity
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

enum class LinkStatus { OFF, CONNECTING, OPEN }

/** El dispositivo que suena cuando no es este (este móvil hace de mando). */
data class RemoteView(val deviceId: String, val name: String, val state: RemoteState?, val receivedAt: Long)

data class DevicesState(
    val status: LinkStatus = LinkStatus.OFF,
    val selfId: String? = null,
    val devices: List<DeviceInfo> = emptyList(),
    val activeId: String? = null,
    /** Esta conexión es la que suena en el activo. */
    val here: Boolean = false,
    val remote: RemoteView? = null,
)

/** Lo que usan los mandos y el selector de dispositivos. */
interface RemoteLink {
    val state: StateFlow<DevicesState>

    /** Orden al que suena (si hay conexión abierta; si no, se pierde). */
    fun send(command: Command)

    /** Pasa la música a ese dispositivo. */
    fun transfer(deviceId: String)

    /** Cambia el nombre de este móvil; false si no vale (vacío o más de 60 caracteres). */
    suspend fun rename(name: String): Boolean
}

/** Quien hace sonar las cosas en este móvil (el servicio de reproducción). Se le llama en el hilo principal. */
interface DeviceExecutor {
    fun run(command: RemoteCommand)
    fun takeover(playback: PlaybackState?, play: Boolean)
    fun restorePaused(playback: PlaybackState)
    fun otherIsActive()
}

private const val DEVICES_PATH = "api/v1/devices/socket"
private const val CLOSE_UNAUTHORIZED = 4401
private const val CLOSE_FULL = 4008
private const val CLOSE_NORMAL = 1000

/**
 * Conexión de la app con el canal de dispositivos. Solo está abierta si la app está en primer plano o sonando (o hace
 * menos de [STOPPED_LINGER_MS] que paró, con el servicio vivo), y hay red y sesión ([shouldConnect]); al abrir manda `hello` (con el mismo `conn` siempre, para que una reconexión
 * sustituya a la vieja sin cortar la música), contesta los `ping` y reconecta (1, 2, 5, 10 y 30 s; 30 s tras un 4008)
 * si se corta o pasan 40 s sin oír nada. Con 4401 no vuelve a intentarlo con ese token.
 */
class DeviceLink(
    http: OkHttpClient,
    private val baseUrl: () -> HttpUrl?,
    private val token: () -> String?,
    private val identity: DeviceIdentity,
    private val connectivity: Connectivity,
    private val loggedIn: StateFlow<Boolean>,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val main: CoroutineDispatcher = Dispatchers.Main,
) : RemoteLink {
    private val http = http.newBuilder().pingInterval(20, TimeUnit.SECONDS).build()
    private val _state = MutableStateFlow(DevicesState())
    override val state: StateFlow<DevicesState> = _state.asStateFlow()

    @Volatile var executor: DeviceExecutor? = null

    private val foreground = MutableStateFlow(false)
    /** Si suena y, si no, desde cuándo dejó de sonar con el servicio vivo (juntos, para cambiarlos a la vez). */
    private data class Sound(val playing: Boolean, val stoppedAt: Long?)
    private val sound = MutableStateFlow(Sound(playing = false, stoppedAt = null))

    /** Si suena y cuánto hace que paró; vuelve a salir al cumplirse [STOPPED_LINGER_MS], para cerrar entonces. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val sounding: Flow<Pair<Boolean, Long?>> = sound.transformLatest { s ->
        val at = s.stoppedAt
        if (s.playing || at == null) return@transformLatest emit(s.playing to null)
        val since = clock() - at
        emit(false to since)
        if (since < STOPPED_LINGER_MS) delay(STOPPED_LINGER_MS - since)
        emit(false to maxOf(clock() - at, STOPPED_LINGER_MS))
    }

    /** Tras cerrar sesión no se vuelve a conectar hasta que la sesión cae y vuelve. */
    private val held = MutableStateFlow(false)
    private val started = AtomicBoolean(false)

    /** El socket, solo mientras está abierto (ya mandado el `hello`). */
    @Volatile private var socket: WebSocket? = null

    /** Token que el servidor rechazó con 4401: con él no se reintenta. */
    @Volatile private var refusedToken: String? = null

    @Volatile private var connection: Job? = null

    /** Lo último publicado: si suena al conectar, sale justo detrás del `hello`. */
    @Volatile private var latest: DeviceState? = null

    /**
     * Reclamar ser el activo: este móvil ha mandado `playing: true` sin serlo y el servidor aún no lo ha visto, así
     * que los `devices` con otro activo que lleguen hasta el que lo hace activo salieron antes y no lo callan.
     * Se acaba con ese `devices`, con un `error`, al cerrarse la conexión o, por si acaso, a los [CLAIM_EXPIRY_MS].
     * Todo lo que mira o cambia la reclamación junto con el estado y el envío va con [lock].
     */
    private val lock = Any()
    private var claimedAt: Long? = null
    private var claimSeq = 0L

    private fun claiming(): Boolean = claimedAt?.let { clock() - it < CLAIM_EXPIRY_MS } ?: false

    /** Empieza una reclamación (con [lock]); devuelve su número, para deshacer solo esta si no sale. */
    private fun startClaim(): Long {
        claimedAt = clock()
        return ++claimSeq
    }

    private fun endClaim() {
        claimedAt = null
    }

    /** Una vez: observa red, sesión, primer plano y «sonando». */
    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch { loggedIn.collect { if (!it) held.value = false } }
        scope.launch {
            combine(foreground, sounding, connectivity.online, loggedIn, held) { f, (p, stoppedFor), o, l, h ->
                shouldConnect(f, p, o, l, stoppedFor) && !h
            }.distinctUntilChanged().collectLatest { want ->
                if (!want) return@collectLatest
                coroutineScope {
                    val job = launch { connectLoop() }
                    connection = job
                    job.join()
                }
            }
        }
    }

    fun setForeground(value: Boolean) {
        foreground.value = value
    }

    /** Suena o deja de sonar (con el servicio de reproducción vivo): al parar, sigue conectado [STOPPED_LINGER_MS]. */
    fun setPlaying(value: Boolean) {
        sound.update { s ->
            when {
                value -> Sound(playing = true, stoppedAt = null)
                s.playing -> Sound(playing = false, stoppedAt = clock())
                else -> s
            }
        }
    }

    /** El servicio de reproducción se ha cerrado: ya no hay nada que mandar desde aquí. */
    fun serviceStopped() {
        sound.value = Sound(playing = false, stoppedAt = null)
    }

    /**
     * Publica lo que suena aquí: solo si está abierto y este es el activo o está sonando (si no, se ignoraría).
     * Sonando sin ser el activo, reclama serlo. Sin conexión se guarda para mandarlo al conectar.
     */
    fun publish(state: DeviceState) {
        latest = state
        synchronized(lock) {
            val active = activeHere()
            if (!active && !state.playing) return
            val claim = if (active) null else startClaim()
            if (!sendMessage(ClientMessage.State(state)) && claim != null && claim == claimSeq) endClaim()
        }
    }

    /** Posición cada [PROGRESS_EVERY_MS] mientras suena: solo cuenta si este es el activo. */
    fun progress(positionMs: Long, playing: Boolean) {
        latest = latest?.copy(positionMs = positionMs, playing = playing)
        if (activeHere()) sendMessage(ClientMessage.Progress(positionMs, playing))
    }

    /** Cierre de sesión: cierra la conexión, vacía el estado y no vuelve a conectar hasta la próxima sesión. */
    suspend fun reset() {
        held.value = loggedIn.value
        refusedToken = null
        latest = null
        socket?.close(CLOSE_NORMAL, null)
        connection?.cancelAndJoin()
        _state.value = DevicesState()
    }

    override fun send(command: Command) {
        sendMessage(ClientMessage.SendCommand(command))
    }

    override fun transfer(deviceId: String) {
        sendMessage(ClientMessage.Transfer(deviceId))
    }

    override suspend fun rename(name: String): Boolean {
        // Sin poder escribir en el disco (lleno, archivo ilegible) no se cambia: no debe tumbar la app.
        val info = try {
            identity.rename(name)
        } catch (_: IOException) {
            null
        } ?: return false
        sendMessage(ClientMessage.Rename(info.name))
        return true
    }

    private fun activeHere(): Boolean {
        val s = _state.value
        return s.activeId != null && s.activeId == s.selfId && s.here
    }

    private fun sendMessage(m: ClientMessage): Boolean = socket?.send(DeviceJson.encode(m)) ?: false

    // --- conexión ---

    private sealed interface Event {
        data object Opened : Event
        data class Text(val text: String) : Event
        data class Closed(val code: Int?) : Event
    }

    private suspend fun connectLoop() {
        var attempt = 0
        try {
            while (true) {
                val tok = token()
                val url = baseUrl()?.let(::socketUrl)
                if (tok != null && tok == refusedToken) awaitCancellation()
                val code = if (tok == null || url == null) null else connectOnce(url, tok) { attempt = 0 }
                _state.value = DevicesState()
                when (code) {
                    CLOSE_UNAUTHORIZED -> {
                        refusedToken = tok
                        awaitCancellation()
                    }
                    CLOSE_FULL -> delay(FULL_WAIT_MS)
                    else -> delay(backoffMs(attempt++))
                }
            }
        } finally {
            _state.value = DevicesState()
        }
    }

    /** Una conexión, de principio a fin. Devuelve el código de cierre (`null` si falla o se queda muda). */
    private suspend fun connectOnce(url: HttpUrl, tok: String, onOpen: () -> Unit): Int? {
        _state.value = DevicesState(status = LinkStatus.CONNECTING)
        val events = Channel<Event>(Channel.UNLIMITED)
        val request = Request.Builder().url(url).header("Authorization", "Bearer $tok").build()
        val ws = http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                events.trySend(Event.Opened)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                events.trySend(Event.Text(text))
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(CLOSE_NORMAL, null)
                events.trySend(Event.Closed(code))
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                events.trySend(Event.Closed(code))
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                events.trySend(Event.Closed(null))
            }
        })
        try {
            while (true) {
                val event = withTimeoutOrNull(DEAD_AFTER_MS) { events.receive() }
                if (event == null) {
                    // Muda: el servidor ya no está (o la red se fue sin avisar); no se espera al cierre ordenado.
                    ws.cancel()
                    return null
                }
                when (event) {
                    Event.Opened -> {
                        // Sin poder leer la identidad del disco, cuenta como un fallo de conexión: se reintenta (y la
                        // espera sigue creciendo, porque aún no ha contado como abierta).
                        val info = try {
                            identity.info()
                        } catch (_: IOException) {
                            ws.cancel()
                            return null
                        }
                        onOpen()
                        synchronized(lock) {
                            // `conn` fijo por instalación (el id del dispositivo): al reconectar, sustituye a la vieja.
                            ws.send(DeviceJson.encode(ClientMessage.Hello(info, conn = info.id)))
                            // Empezó a sonar sin conexión (auriculares, coche): reclama ser el activo tras el `hello`.
                            val pending = latest?.takeIf { it.playing && sound.value.playing }
                            if (pending != null) {
                                startClaim()
                                ws.send(DeviceJson.encode(ClientMessage.State(pending)))
                            }
                            socket = ws
                            _state.value = DevicesState(status = LinkStatus.OPEN, selfId = info.id)
                        }
                    }
                    is Event.Text -> DeviceJson.decode(event.text)?.let { handle(ws, it) }
                    is Event.Closed -> return event.code
                }
            }
        } finally {
            synchronized(lock) {
                socket = null
                endClaim()
            }
            ws.close(CLOSE_NORMAL, null)
        }
    }

    private fun handle(ws: WebSocket, msg: ServerMessage) {
        when (msg) {
            ServerMessage.Ping -> ws.send(DeviceJson.encode(ClientMessage.Pong))
            is ServerMessage.Devices -> onDevices(msg)
            is ServerMessage.State -> _state.update { s ->
                val r = s.remote
                if (r != null && r.deviceId == msg.deviceId) s.copy(remote = r.copy(state = msg.state, receivedAt = clock())) else s
            }
            is ServerMessage.RunCommand -> if (_state.value.remote == null) onMain { run(msg.command) }
            is ServerMessage.Takeover -> {
                _state.update { it.copy(remote = null) }
                onMain { takeover(msg.playback, msg.play) }
            }
            is ServerMessage.Ended -> {
                _state.update { it.copy(remote = null) }
                msg.playback?.let { pb -> onMain { restorePaused(pb) } }
            }
            // El servidor no ha aceptado lo último (p. ej. el `state` con el que se reclamaba).
            is ServerMessage.Error -> synchronized(lock) { endClaim() }
        }
    }

    /** Hay un activo y no es esta conexión: este móvil pasa a mando y, si sonaba, se calla. */
    private fun onDevices(msg: ServerMessage.Devices) {
        val controller = synchronized(lock) {
            val prev = _state.value
            val activeId = msg.activeId
            val activeHere = activeId != null && activeId == prev.selfId && msg.here
            if (activeHere) endClaim()
            // Mientras se reclama, un `devices` con otro activo es de antes de que el servidor viera el `state`.
            val controller = activeId != null && !activeHere && !claiming()
            val remote = if (controller) {
                val name = msg.devices.firstOrNull { it.id == activeId }?.name ?: ""
                val old = prev.remote?.takeIf { it.deviceId == activeId }
                RemoteView(activeId!!, name, old?.state, old?.receivedAt ?: clock())
            } else {
                null
            }
            _state.value = prev.copy(devices = msg.devices, activeId = activeId, here = msg.here, remote = remote)
            controller
        }
        if (controller) onMain { otherIsActive() }
    }

    private fun onMain(block: DeviceExecutor.() -> Unit) {
        val ex = executor ?: return
        scope.launch(main) { ex.block() }
    }

    private fun socketUrl(base: HttpUrl): HttpUrl {
        val b = base.newBuilder()
        for (part in DEVICES_PATH.split('/')) b.addPathSegment(part)
        return b.build()
    }
}
