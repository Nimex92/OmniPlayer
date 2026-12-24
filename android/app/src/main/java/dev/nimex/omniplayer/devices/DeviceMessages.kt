@file:OptIn(ExperimentalSerializationApi::class)

package dev.nimex.omniplayer.devices

import dev.nimex.omniplayer.api.PlaybackState
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.playback.MAX_QUEUE
import dev.nimex.omniplayer.playback.capQueue
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonClassDiscriminator

/*
 * Fase 7: protocolo del canal de dispositivos (`/api/v1/devices/socket`), el mismo que `src/api/devices.ts`.
 * `api/devices-examples.json` trae un ejemplo de cada mensaje y lo prueban el servidor, la web y la app.
 */

@Serializable
data class DeviceInfo(val id: String, val name: String, val kind: String)

/** Lo que publica el que suena. `trackIds` ≤ 1000, `order` es una permutación de sus índices. */
@Serializable
data class DeviceState(
    val trackIds: List<String>,
    val order: List<Int>,
    val index: Int,
    val positionMs: Long,
    val playing: Boolean,
    val shuffle: Boolean,
    val repeat: String,
    val volume: Float,
)

/** Lo que ven los mandos: la canción resuelta, no la cola entera. */
@Serializable
data class RemoteState(
    val track: Track? = null,
    val index: Int,
    val length: Int,
    val positionMs: Long,
    val playing: Boolean,
    val shuffle: Boolean,
    val repeat: String,
    val volume: Float,
)

/** Orden de un mando al que suena. */
@Serializable
@JsonClassDiscriminator("kind")
sealed interface Command {
    @Serializable @SerialName("play") data object Play : Command
    @Serializable @SerialName("pause") data object Pause : Command
    @Serializable @SerialName("next") data object Next : Command
    @Serializable @SerialName("prev") data object Prev : Command
    @Serializable @SerialName("seek") data class Seek(val positionMs: Long) : Command
    @Serializable @SerialName("playQueue")
    data class PlayQueue(val trackIds: List<String>, val index: Int, val shuffle: Boolean) : Command
    @Serializable @SerialName("shuffle") data class Shuffle(val on: Boolean) : Command
    @Serializable @SerialName("repeat") data class Repeat(val mode: String) : Command
    @Serializable @SerialName("volume") data class Volume(val value: Float) : Command
}

/** Como [Command], pero `playQueue` llega con las canciones ya resueltas por el servidor. */
@Serializable
@JsonClassDiscriminator("kind")
sealed interface RemoteCommand {
    @Serializable @SerialName("play") data object Play : RemoteCommand
    @Serializable @SerialName("pause") data object Pause : RemoteCommand
    @Serializable @SerialName("next") data object Next : RemoteCommand
    @Serializable @SerialName("prev") data object Prev : RemoteCommand
    @Serializable @SerialName("seek") data class Seek(val positionMs: Long) : RemoteCommand
    @Serializable @SerialName("playQueue")
    data class PlayQueue(val tracks: List<Track>, val index: Int, val shuffle: Boolean) : RemoteCommand
    @Serializable @SerialName("shuffle") data class Shuffle(val on: Boolean) : RemoteCommand
    @Serializable @SerialName("repeat") data class Repeat(val mode: String) : RemoteCommand
    @Serializable @SerialName("volume") data class Volume(val value: Float) : RemoteCommand
}

/** Lo que manda la app. */
@Serializable
sealed interface ClientMessage {
    /** El primero. `conn`: id de esta conexión; al reconectar con el mismo, el servidor sustituye la vieja. */
    @Serializable @SerialName("hello") data class Hello(val device: DeviceInfo, val conn: String? = null) : ClientMessage
    @Serializable @SerialName("state") data class State(val state: DeviceState) : ClientMessage
    @Serializable @SerialName("progress") data class Progress(val positionMs: Long, val playing: Boolean) : ClientMessage
    @Serializable @SerialName("command") data class SendCommand(val command: Command) : ClientMessage
    @Serializable @SerialName("transfer") data class Transfer(val to: String) : ClientMessage
    @Serializable @SerialName("rename") data class Rename(val name: String) : ClientMessage
    @Serializable @SerialName("pong") data object Pong : ClientMessage
}

/** Lo que manda el servidor. */
@Serializable
sealed interface ServerMessage {
    /** `here`: esta conexión es la que suena en el activo. */
    @Serializable @SerialName("devices")
    data class Devices(val devices: List<DeviceInfo>, val activeId: String? = null, val here: Boolean = false) : ServerMessage
    @Serializable @SerialName("state") data class State(val deviceId: String, val state: RemoteState) : ServerMessage
    @Serializable @SerialName("command") data class RunCommand(val command: RemoteCommand) : ServerMessage
    @Serializable @SerialName("takeover") data class Takeover(val playback: PlaybackState? = null, val play: Boolean) : ServerMessage
    @Serializable @SerialName("ended") data class Ended(val playback: PlaybackState? = null) : ServerMessage
    @Serializable @SerialName("ping") data object Ping : ServerMessage
    @Serializable @SerialName("error") data class Error(val message: String) : ServerMessage
}

/** JSON del canal: discriminador `type` (y `kind` en las órdenes); lo que no se entiende es `null`. */
object DeviceJson {
    private val json = Json {
        classDiscriminator = "type"
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    fun encode(m: ClientMessage): String = json.encodeToString(ClientMessage.serializer(), m)

    fun decode(text: String): ServerMessage? = try {
        json.decodeFromString(ServerMessage.serializer(), text)
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

/** Lo que publica el que suena: la cola recortada como en `PUT /me/playback`, más si suena y el volumen. */
fun PlaybackState.toDeviceState(playing: Boolean, volume: Float): DeviceState? {
    val full = copy(trackIds = trackIds ?: tracks?.map { it.id })
    val s = capQueue(full)
    val ids = s.trackIds?.takeIf { it.isNotEmpty() } ?: return null
    return DeviceState(ids, s.order, s.index, s.positionMs, playing, s.shuffle, s.repeat, volume)
}

/** Orden de poner otra cola en el que suena; si pasa de 1000, la misma ventana que la web (200 antes como mucho). */
fun playQueueCommand(tracks: List<Track>, start: Int, shuffle: Boolean): Command.PlayQueue {
    val from = if (tracks.size > MAX_QUEUE) minOf(maxOf(0, start - 200), tracks.size - MAX_QUEUE) else 0
    val ids = tracks.subList(from, minOf(tracks.size, from + MAX_QUEUE)).map { it.id }
    return Command.PlayQueue(ids, start - from, shuffle)
}
