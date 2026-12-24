package dev.nimex.omniplayer.ui

import androidx.media3.common.Player
import dev.nimex.omniplayer.devices.Command
import dev.nimex.omniplayer.devices.DeviceInfo
import dev.nimex.omniplayer.devices.DevicesState
import dev.nimex.omniplayer.devices.LinkStatus
import dev.nimex.omniplayer.devices.RemoteState
import dev.nimex.omniplayer.devices.RemoteView
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RemoteAwareControlsTest {
    private val local = FakePlayerControls()
    private val link = FakeRemoteLink()
    private var now = 100_000L
    private val tres = listOf(track("t1"), track("t2"), track("t3"))
    private val pc = DeviceInfo("pc-123456", "Chrome en Linux", "computer")
    private val me = DeviceInfo("movil-1234", "Xiaomi 14T", "phone")

    private fun TestScope.controls() = RemoteAwareControls(local, link, backgroundScope, clock = { now })

    /** Suena en el PC: este móvil hace de mando. */
    private fun remotePlaying(
        positionMs: Long = 5_000,
        playing: Boolean = true,
        repeat: String = "off",
        shuffle: Boolean = false,
        receivedAt: Long = now,
    ) {
        val state = RemoteState(track("t9"), 1, 3, positionMs, playing, shuffle, repeat, 0.8f)
        link.state.value = DevicesState(
            LinkStatus.OPEN, me.id, listOf(pc, me), pc.id, here = false,
            remote = RemoteView(pc.id, pc.name, state, receivedAt),
        )
    }

    @Test
    fun sinRemotoTodoVaAlLocal() = runTest(UnconfinedTestDispatcher()) {
        val c = controls()
        c.togglePlay()
        c.playQueue(tres, 2, false)
        c.next()
        assertEquals(listOf("togglePlay", "playQueue:t1,t2,t3:2:false", "next"), local.calls)
        assertTrue(link.sent.isEmpty())
        assertEquals(1_000L, c.positionMs())
    }

    @Test
    fun conRemotoLasOrdenesVanAlQueSuena() = runTest(UnconfinedTestDispatcher()) {
        val c = controls()
        remotePlaying()
        c.togglePlay()
        c.playQueue(tres, 2, false)
        c.seekTo(30_000)
        c.toggleShuffle()
        c.cycleRepeat()
        c.next()
        c.previous()
        assertEquals(
            listOf(
                Command.Pause, Command.PlayQueue(listOf("t1", "t2", "t3"), 2, false), Command.Seek(30_000),
                Command.Shuffle(true), Command.Repeat("all"), Command.Next, Command.Prev,
            ),
            link.sent,
        )
        assertTrue(local.calls.isEmpty())
    }

    @Test
    fun enPausaPideReproducirYLaRepeticionDaLaVuelta() = runTest(UnconfinedTestDispatcher()) {
        val c = controls()
        remotePlaying(playing = false, repeat = "all", shuffle = true)
        c.togglePlay()
        c.cycleRepeat()
        c.toggleShuffle()
        remotePlaying(repeat = "one")
        c.cycleRepeat()
        assertEquals(listOf(Command.Play, Command.Repeat("one"), Command.Shuffle(false), Command.Repeat("off")), link.sent)
    }

    @Test
    fun elVolumenSoloSeMandaConRemoto() = runTest(UnconfinedTestDispatcher()) {
        val c = controls()
        c.setVolume(0.5f)
        assertTrue(link.sent.isEmpty())
        remotePlaying()
        c.setVolume(1.5f)
        assertEquals(listOf(Command.Volume(1f)), link.sent)
    }

    @Test
    fun loQueSuenaSaleDelRemotoYVuelveAlLocal() = runTest(UnconfinedTestDispatcher()) {
        local.state.value = NowPlaying(track("t1"), isPlaying = false, durationMs = 180_000)
        val c = controls()
        assertEquals("t1", c.nowPlaying.value.track?.id)

        remotePlaying(repeat = "one", shuffle = true)
        val n = c.nowPlaying.value
        assertEquals("t9", n.track?.id)
        assertTrue(n.isPlaying)
        assertEquals(180_000L, n.durationMs)
        assertTrue(n.shuffle)
        assertEquals(Player.REPEAT_MODE_ONE, n.repeatMode)
        assertTrue(n.hasNext)
        assertTrue(n.hasPrevious)

        link.state.value = link.state.value.copy(activeId = null, remote = null)
        assertEquals("t1", c.nowPlaying.value.track?.id)
    }

    @Test
    fun laPosicionAvanzaDesdeQueLlego() = runTest(UnconfinedTestDispatcher()) {
        val c = controls()
        remotePlaying(positionMs = 5_000, receivedAt = now - 2_000)
        assertEquals(7_000L, c.positionMs())
        remotePlaying(positionMs = 5_000, playing = false, receivedAt = now - 2_000)
        assertEquals(5_000L, c.positionMs())
        // No pasa del final de la canción.
        remotePlaying(positionMs = 179_000, receivedAt = now - 5_000)
        assertEquals(180_000L, c.positionMs())
    }

    @Test
    fun remotoSinEstadoTodaviaNoEnsenaNada() = runTest(UnconfinedTestDispatcher()) {
        local.state.value = NowPlaying(track("t1"))
        val c = controls()
        link.state.value = DevicesState(LinkStatus.OPEN, me.id, listOf(pc, me), pc.id, remote = RemoteView(pc.id, pc.name, null, now))
        assertNull(c.nowPlaying.value.track)
        assertEquals(0L, c.positionMs())
    }

    /** C6: poner algo a sonar desde cualquier pantalla pasa por los mandos, también cuando suena en otro. */
    @Test
    fun ponerAlgoASonarSiendoMandoLoMandaAlQueSuena() = runTest(UnconfinedTestDispatcher()) {
        val c = controls()
        val messages = Messages()
        var asked = 0
        val play = playAction(c, messages, online = { true }, done = { emptySet() }, beforeLocalPlay = { asked++ })

        play(tres, 1, true, true)
        assertEquals(listOf("playQueue:t1,t2,t3:1:true"), local.calls)
        assertEquals(1, asked)

        remotePlaying()
        play(tres, 2, false, true)
        assertEquals(listOf(Command.PlayQueue(listOf("t1", "t2", "t3"), 2, false)), link.sent)
        assertEquals(1, local.calls.size)
        assertEquals(1, asked)
    }
}
