package dev.nimex.omniplayer.devices

import dev.nimex.omniplayer.api.PlaybackState
import dev.nimex.omniplayer.api.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Las órdenes que se cumplen al momento, sin cargar nada. */
interface PlayerControls {
    fun play()
    fun pause()
    fun next()
    fun previous()
    fun seekTo(ms: Long)
    fun setShuffle(on: Boolean)
    fun setRepeat(mode: String)
    fun setVolume(value: Float)
}

/** Lo que una orden de otro dispositivo puede hacer en el reproductor de este móvil. */
interface CommandTarget : PlayerControls {
    fun playTracks(tracks: List<Track>, index: Int, shuffle: Boolean)
}

/** Ejecuta una orden de un mando (volumen recortado a 0–1; una cola vacía no se pone). */
fun runCommand(command: RemoteCommand, target: CommandTarget) {
    when (command) {
        RemoteCommand.Play -> target.play()
        RemoteCommand.Pause -> target.pause()
        RemoteCommand.Next -> target.next()
        RemoteCommand.Prev -> target.previous()
        is RemoteCommand.Seek -> target.seekTo(command.positionMs.coerceAtLeast(0))
        is RemoteCommand.PlayQueue -> if (command.tracks.isNotEmpty()) {
            target.playTracks(command.tracks, command.index.coerceIn(0, command.tracks.lastIndex), command.shuffle)
        }
        is RemoteCommand.Shuffle -> target.setShuffle(command.on)
        is RemoteCommand.Repeat -> target.setRepeat(command.mode)
        is RemoteCommand.Volume -> if (!command.value.isNaN()) target.setVolume(command.value.coerceIn(0f, 1f))
    }
}

/** El reproductor del servicio visto por [RemoteExecutor]. [Q] es la cola ya preparada (los `MediaItem`). */
interface RemotePlayer<Q : Any> : PlayerControls {
    /** Suena o va a sonar. */
    val playWhenReady: Boolean

    /** Prepara la cola de [playback] (puede tardar); null si no se puede. */
    suspend fun fetch(playback: PlaybackState): Q?

    /** Pone esa cola en el reproductor, en pausa. */
    fun restore(playback: PlaybackState, queue: Q)

    /** Prepara las canciones de un `playQueue` (puede tardar): la cola y dónde empieza; null si no queda ninguna. */
    suspend fun fetchTracks(tracks: List<Track>, index: Int): Pair<Q, Int>?

    /** Pone esa cola desde [index] y suena. */
    fun playQueue(queue: Q, index: Int, shuffle: Boolean)
}

/**
 * Lo que hace el servicio con lo que llega del canal de dispositivos. Se le llama en el hilo principal.
 *
 * Una cola traída por otro dispositivo (`takeover`, `ended`) no se guarda en `/me/playback` hasta que suene aquí
 * ([maySave]): puede ser más vieja que lo que este móvil hizo sin red, y eso tiene que ganar.
 */
class RemoteExecutor<Q : Any>(
    private val player: RemotePlayer<Q>,
    private val scope: CoroutineScope,
) : DeviceExecutor {
    /** Hay en el reproductor una cola de otro dispositivo que aún no ha sonado aquí. */
    private var holding = false

    /** Cada carga o cambio sube la generación: una carga más vieja que termine después no pisa nada. */
    private var generation = 0L

    /** ¿Se puede guardar lo que hay en el reproductor en «seguir por donde iba»? */
    fun maySave(): Boolean = !holding

    /** Empieza a sonar aquí: lo que haya ya es de este móvil. */
    fun onPlaying() {
        holding = false
    }

    /** El usuario ha puesto otra cola en este móvil: fuera las cargas pendientes y se guarda como siempre. */
    fun queueChanged() {
        generation++
        holding = false
    }

    /** Las órdenes van al reproductor; poner otra cola, con la misma generación que un traspaso. */
    private val target = object : CommandTarget, PlayerControls by player {
        override fun playTracks(tracks: List<Track>, index: Int, shuffle: Boolean) {
            val gen = ++generation
            scope.launch {
                val (queue, start) = player.fetchTracks(tracks, index) ?: return@launch
                // Mientras se cargaba, otro pasó a sonar o el usuario puso otra cola aquí: no suena ni reclama nada.
                if (gen != generation) return@launch
                player.playQueue(queue, start, shuffle)
            }
        }
    }

    override fun run(command: RemoteCommand) {
        runCommand(command, target)
    }

    override fun takeover(playback: PlaybackState?, play: Boolean) {
        val gen = ++generation
        if (playback == null) {
            if (play) player.play()
            return
        }
        scope.launch {
            val queue = player.fetch(playback) ?: return@launch
            if (gen != generation) return@launch
            load(playback, queue)
            if (play) player.play()
        }
    }

    override fun restorePaused(playback: PlaybackState) {
        if (player.playWhenReady) return
        val gen = ++generation
        scope.launch {
            val queue = player.fetch(playback) ?: return@launch
            if (gen != generation || player.playWhenReady) return@launch
            load(playback, queue)
        }
    }

    /** Llega con cada `devices` mientras este móvil es mando: tiene que poder repetirse sin efecto. */
    override fun otherIsActive() {
        generation++
        if (player.playWhenReady) player.pause()
    }

    private fun load(playback: PlaybackState, queue: Q) {
        holding = true
        player.restore(playback, queue)
    }
}
