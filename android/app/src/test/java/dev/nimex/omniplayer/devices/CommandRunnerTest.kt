package dev.nimex.omniplayer.devices

import dev.nimex.omniplayer.api.PlaybackState
import dev.nimex.omniplayer.api.Track
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CommandRunnerTest {
    /** Apunta cada llamada; hace de reproductor del servicio. */
    private class FakeTarget : RemotePlayer<List<String>>, CommandTarget {
        val calls = mutableListOf<String>()
        override var playWhenReady = false

        /** Lo que tarda en cargar la cola (null: al momento). */
        var pending: CompletableDeferred<Unit>? = null

        /** Lo que haría el servicio al cambiar la cola: guardar si se puede. */
        var onRestore: () -> Unit = {}

        override fun play() { calls += "play"; playWhenReady = true }
        override fun pause() { calls += "pause"; playWhenReady = false }
        override fun next() { calls += "next" }
        override fun previous() { calls += "previous" }
        override fun seekTo(ms: Long) { calls += "seekTo($ms)" }
        override fun playTracks(tracks: List<Track>, index: Int, shuffle: Boolean) {
            calls += "playTracks(${tracks.map { it.id }}, $index, $shuffle)"
        }
        override fun setShuffle(on: Boolean) { calls += "setShuffle($on)" }
        override fun setRepeat(mode: String) { calls += "setRepeat($mode)" }
        override fun setVolume(value: Float) { calls += "setVolume($value)" }

        override suspend fun fetch(playback: PlaybackState): List<String>? {
            pending?.await()
            return playback.tracks?.map { it.id }?.takeIf { it.isNotEmpty() }
        }

        override fun restore(playback: PlaybackState, queue: List<String>) {
            calls += "restore($queue@${playback.positionMs})"
            onRestore()
        }

        override suspend fun fetchTracks(tracks: List<Track>, index: Int): Pair<List<String>, Int>? {
            pending?.await()
            return tracks.map { it.id }.takeIf { it.isNotEmpty() }?.let { it to index }
        }

        override fun playQueue(queue: List<String>, index: Int, shuffle: Boolean) {
            calls += "playQueue($queue, $index, $shuffle)"
            playWhenReady = true
        }
    }

    private fun track(id: String) = Track(id, "T$id", "A", "B", "b", "a")

    private fun playback(vararg ids: String, positionMs: Long = 42_000) = PlaybackState(
        trackIds = ids.toList(),
        tracks = ids.map(::track),
        order = ids.indices.toList(),
        index = 0,
        positionMs = positionMs,
        shuffle = false,
        repeat = "off",
    )

    private fun run(command: RemoteCommand): List<String> {
        val target = FakeTarget()
        runCommand(command, target)
        return target.calls
    }

    @Test fun cadaOrdenLlamaASuMetodo() {
        val dos = listOf(track("a"), track("b"))
        assertEquals(listOf("play"), run(RemoteCommand.Play))
        assertEquals(listOf("pause"), run(RemoteCommand.Pause))
        assertEquals(listOf("next"), run(RemoteCommand.Next))
        assertEquals(listOf("previous"), run(RemoteCommand.Prev))
        assertEquals(listOf("seekTo(42000)"), run(RemoteCommand.Seek(42_000)))
        assertEquals(listOf("playTracks([a, b], 1, true)"), run(RemoteCommand.PlayQueue(dos, 1, true)))
        assertEquals(listOf("setShuffle(true)"), run(RemoteCommand.Shuffle(true)))
        assertEquals(listOf("setRepeat(one)"), run(RemoteCommand.Repeat("one")))
        assertEquals(listOf("setVolume(0.5)"), run(RemoteCommand.Volume(0.5f)))
    }

    @Test fun elVolumenSeRecortaEntre0Y1() {
        assertEquals(listOf("setVolume(1.0)"), run(RemoteCommand.Volume(1.7f)))
        assertEquals(listOf("setVolume(0.0)"), run(RemoteCommand.Volume(-0.2f)))
        assertEquals(emptyList<String>(), run(RemoteCommand.Volume(Float.NaN)))
    }

    @Test fun unaColaVaciaNoSePone() {
        assertEquals(emptyList<String>(), run(RemoteCommand.PlayQueue(emptyList(), 0, false)))
    }

    private fun executor(target: FakeTarget) =
        RemoteExecutor(target, CoroutineScope(UnconfinedTestDispatcher()))

    @Test fun otroActivoPausaSoloUnaVez() {
        val target = FakeTarget().apply { playWhenReady = true }
        val ex = executor(target)
        // DeviceLink lo llama con cada `devices` mientras este móvil es mando.
        ex.otherIsActive()
        ex.otherIsActive()
        ex.otherIsActive()
        assertEquals(listOf("pause"), target.calls)
    }

    @Test fun traspasoCargaYSuenaSiSePide() {
        val target = FakeTarget()
        executor(target).takeover(playback("a", "b"), play = true)
        assertEquals(listOf("restore([a, b]@42000)", "play"), target.calls)

        val paused = FakeTarget()
        executor(paused).takeover(playback("a"), play = false)
        assertEquals(listOf("restore([a]@42000)"), paused.calls)
    }

    @Test fun traspasoSinColaSoloSuena() {
        val target = FakeTarget()
        executor(target).takeover(null, play = true)
        assertEquals(listOf("play"), target.calls)
    }

    @Test fun finDelOtroCargaEnPausaSoloSiAquiNoVaASonar() {
        val idle = FakeTarget()
        executor(idle).restorePaused(playback("a"))
        assertEquals(listOf("restore([a]@42000)"), idle.calls)

        val playing = FakeTarget().apply { playWhenReady = true }
        executor(playing).restorePaused(playback("a"))
        assertEquals(emptyList<String>(), playing.calls)
    }

    @Test fun siEmpiezaASonarMientrasCargaNoSePisa() {
        val target = FakeTarget().apply { pending = CompletableDeferred() }
        executor(target).restorePaused(playback("a"))
        target.playWhenReady = true // play en el coche mientras se cargaba
        target.pending!!.complete(Unit)
        assertEquals(emptyList<String>(), target.calls)
    }

    @Test fun otroActivoCancelaUnaCargaPendiente() {
        val target = FakeTarget().apply { pending = CompletableDeferred() }
        val ex = executor(target)
        ex.takeover(playback("a"), play = true)
        ex.otherIsActive()
        target.pending!!.complete(Unit)
        assertEquals(emptyList<String>(), target.calls)
    }

    @Test fun trasEndedNoSeGuardaHastaQueSuene() {
        val target = FakeTarget()
        val ex = executor(target)
        val saves = mutableListOf<Boolean>()
        // Como el servicio: poner la cola cambia de canción y eso intenta guardar en `/me/playback`.
        target.onRestore = { saves += ex.maySave() }
        assertTrue(ex.maySave())

        ex.restorePaused(playback("a"))
        assertEquals(listOf(false), saves)
        assertFalse("lo del móvil sin red tiene que ganar", ex.maySave())

        ex.onPlaying()
        assertTrue(ex.maySave())
    }

    @Test fun trasUnTraspasoEnPausaTampocoSeGuarda() {
        val target = FakeTarget()
        val ex = executor(target)
        val saves = mutableListOf<Boolean>()
        target.onRestore = { saves += ex.maySave() }
        ex.takeover(playback("a"), play = false)
        assertEquals(listOf(false), saves)
        assertFalse(ex.maySave())

        // El usuario pone otra cola en la app: vuelve a guardarse como siempre.
        ex.queueChanged()
        assertTrue(ex.maySave())
    }

    @Test fun ponerOtraColaLaCargaYSuena() {
        val target = FakeTarget()
        executor(target).run(RemoteCommand.PlayQueue(listOf(track("a"), track("b")), 1, true))
        assertEquals(listOf("playQueue([a, b], 1, true)"), target.calls)
    }

    @Test fun unaColaQueTerminaDeCargarTardeNoSuena() {
        // Otro dispositivo pasa a sonar mientras se resolvían las canciones.
        val target = FakeTarget().apply { pending = CompletableDeferred() }
        val ex = executor(target)
        ex.run(RemoteCommand.PlayQueue(listOf(track("a")), 0, false))
        ex.otherIsActive()
        target.pending!!.complete(Unit)
        assertEquals(emptyList<String>(), target.calls)

        // El usuario pone otra cola en el móvil mientras tanto.
        val local = FakeTarget().apply { pending = CompletableDeferred() }
        val ex2 = executor(local)
        ex2.run(RemoteCommand.PlayQueue(listOf(track("a")), 0, false))
        ex2.queueChanged()
        local.pending!!.complete(Unit)
        assertEquals(emptyList<String>(), local.calls)

        // Y una segunda orden de cola gana a la primera.
        val twice = FakeTarget().apply { pending = CompletableDeferred() }
        val ex3 = executor(twice)
        ex3.run(RemoteCommand.PlayQueue(listOf(track("a")), 0, false))
        ex3.run(RemoteCommand.PlayQueue(listOf(track("b")), 0, false))
        twice.pending!!.complete(Unit)
        assertEquals(listOf("playQueue([b], 0, false)"), twice.calls)
    }

    @Test fun sinNadaRemotoSeGuardaComoSiempre() {
        val ex = executor(FakeTarget())
        ex.otherIsActive()
        ex.run(RemoteCommand.Next)
        assertTrue(ex.maySave())
    }
}
