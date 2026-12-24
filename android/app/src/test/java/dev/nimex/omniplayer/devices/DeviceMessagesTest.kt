package dev.nimex.omniplayer.devices

import dev.nimex.omniplayer.api.PlaybackState
import dev.nimex.omniplayer.api.Track
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Los ejemplos de `api/devices-examples.json` (los mismos que prueban el servidor y la web). */
class DeviceMessagesTest {
    private val examples: JsonObject = Json.parseToJsonElement(File("../../api/devices-examples.json").readText()).jsonObject
    private val client = examples.getValue("client").jsonObject
    private val server = examples.getValue("server").jsonObject

    private fun decode(name: String): ServerMessage? = DeviceJson.decode(server.getValue(name).toString())
    private fun encoded(m: ClientMessage): JsonElement = Json.parseToJsonElement(DeviceJson.encode(m))

    private val ids = listOf("0a1b2c3d4e5f60718293a4b5c6d7e8f9", "1f2e3d4c5b6a79881726354453627180")
    private val chrome = DeviceInfo("3f1c2a9e-0000-4000-8000-000000000001", "Chrome en Linux", "computer")

    @Test fun mensajesDelServidor() {
        val devices = decode("devices") as ServerMessage.Devices
        assertEquals("Chrome en Linux", devices.devices[0].name)
        assertEquals("phone", devices.devices[1].kind)
        assertEquals(chrome.id, devices.activeId)
        assertEquals(false, devices.here)

        val state = decode("state") as ServerMessage.State
        assertEquals(chrome.id, state.deviceId)
        assertEquals("Numb", state.state.track?.title)
        assertEquals(0.8f, state.state.volume)

        assertEquals(ServerMessage.RunCommand(RemoteCommand.Next), decode("command_next"))
        val queue = (decode("command_playQueue") as ServerMessage.RunCommand).command as RemoteCommand.PlayQueue
        assertEquals(1, queue.tracks.size)
        assertEquals("Papercut", queue.tracks[0].title)

        val takeover = decode("takeover") as ServerMessage.Takeover
        assertEquals(42000L, takeover.playback?.positionMs)
        assertTrue(takeover.play)
        assertEquals(42000L, (decode("ended") as ServerMessage.Ended).playback?.positionMs)
        assertEquals(ServerMessage.Ping, decode("ping"))
        assertEquals("No hay ningún dispositivo sonando.", (decode("error") as ServerMessage.Error).message)
    }

    @Test fun tiposDesconocidosSonNull() {
        assertNull(DeviceJson.decode("""{"type":"nada"}"""))
        assertNull(DeviceJson.decode("no es json"))
        assertNull(DeviceJson.decode("""{"type":"command","command":{"kind":"nada"}}"""))
    }

    @Test fun mensajesDeLaApp() {
        assertEquals(client["hello"], encoded(ClientMessage.Hello(chrome, conn = "9b2e7d41-0000-4000-8000-000000000002")))
        val state = DeviceState(ids, listOf(1, 0), 0, 42000, playing = true, shuffle = true, repeat = "all", volume = 0.8f)
        assertEquals(client["state"], encoded(ClientMessage.State(state)))
        assertEquals(client["progress"], encoded(ClientMessage.Progress(47000, true)))
        assertEquals(client["command_seek"], encoded(ClientMessage.SendCommand(Command.Seek(90000))))
        assertEquals(client["command_playQueue"], encoded(ClientMessage.SendCommand(Command.PlayQueue(ids, 1, false))))
        assertEquals(client["transfer"], encoded(ClientMessage.Transfer(chrome.id)))
        assertEquals(client["rename"], encoded(ClientMessage.Rename("Sobremesa-PC")))
        assertEquals(client["pong"], encoded(ClientMessage.Pong))
    }

    @Test fun helloSinConnNoLoLleva() {
        assertEquals(null, encoded(ClientMessage.Hello(chrome)).jsonObject["conn"])
    }

    private fun tracks(n: Int) = List(n) { Track("t$it", "Canción $it", "Artista", "Álbum", "al", "ar") }

    @Test fun estadoQueSePublicaRecortaComoLaCola() {
        val pb = PlaybackState(
            trackIds = List(1500) { "t$it" }, order = List(1500) { it }, index = 1200,
            positionMs = 3000, shuffle = false, repeat = "off",
        )
        val s = pb.toDeviceState(playing = true, volume = 0.5f)!!
        assertEquals(1000, s.trackIds.size)
        assertEquals("t500", s.trackIds[0])
        assertEquals("t1200", s.trackIds[s.order[s.index]])
        assertEquals(true, s.playing)
        assertEquals(0.5f, s.volume)
        assertEquals(3000L, s.positionMs)
        assertNull(pb.copy(trackIds = null).toDeviceState(true, 1f))
    }

    @Test fun ponerOtraColaUsaLaMismaVentanaQueLaWeb() {
        val big = playQueueCommand(tracks(1500), 1200, true)
        assertEquals(1000, big.trackIds.size)
        assertEquals("t500", big.trackIds[0])
        assertEquals(700, big.index)
        assertEquals("t1200", big.trackIds[big.index])
        assertTrue(big.shuffle)

        val small = playQueueCommand(tracks(30), 5, false)
        assertEquals(30, small.trackIds.size)
        assertEquals(5, small.index)
    }
}
