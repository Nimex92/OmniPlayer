package dev.nimex.omniplayer.discover

import dev.nimex.omniplayer.api.ApiException
import dev.nimex.omniplayer.api.DownloadJob
import dev.nimex.omniplayer.api.ExternalTrack
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.ui.FakeClipAudio
import dev.nimex.omniplayer.ui.FakeLibraryApi
import dev.nimex.omniplayer.ui.FakePlayerControls
import dev.nimex.omniplayer.ui.Messages
import dev.nimex.omniplayer.ui.NowPlaying
import dev.nimex.omniplayer.ui.trackOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ExternalDownloadsTest {
    private val api = FakeLibraryApi()
    private val player = FakePlayerControls()
    private val messages = Messages()
    private val played = mutableListOf<List<Track>>()
    private var changed = 0

    private fun t(id: Long) = ExternalTrack(id, "T", "Artista externo", "Disco externo")
    private fun job(status: String, trackId: String? = null, error: String? = null, progress: Double? = null) =
        DownloadJob("j1", 7, "T", "Artista externo", status, progress, error, trackId)

    private var attached: AttachedPlayer? = null

    private fun TestScope.attach(controls: FakePlayerControls = player) = AttachedPlayer(
        controls, { played += it }, PreviewPlayer(FakeClipAudio(), controls, { null }, messages, backgroundScope),
    ).also { attached = it }

    private fun TestScope.downloads(): ExternalDownloads {
        if (attached == null) attach()
        return ExternalDownloads(api, { attached }, messages, this, { changed++ }, pollMs = 700)
    }

    @Test
    fun laQueAcabaSuena() = runTest {
        api.jobs += job("downloading", progress = 40.0)
        api.jobs += job("done", trackId = "t9")
        val d = downloads()
        d.start(t(7))
        runCurrent()
        assertEquals("queued", d.jobs.value[7]?.status)
        advanceTimeBy(701)
        assertEquals("downloading", d.jobs.value[7]?.status)
        advanceUntilIdle()
        assertEquals(listOf(listOf(trackOf("t9"))), played)
        assertTrue("track:t9" in api.calls)
        assertTrue(d.jobs.value.isEmpty())
        assertEquals(1, changed)
    }

    @Test
    fun siCambiaLaCancionNoSuenaYAvisa() = runTest {
        api.jobs += job("downloading")
        api.jobs += job("done", trackId = "t9")
        val d = downloads()
        d.start(t(7))
        runCurrent()
        player.state.value = NowPlaying(trackOf("t2"), isPlaying = true)
        advanceUntilIdle()
        assertTrue(played.isEmpty())
        assertEquals("«T» ya está en tu biblioteca", messages.flow.first())
        assertEquals(1, changed)
    }

    @Test
    fun dosPedidasSoloSuenaLaUltima() = runTest {
        api.jobs += job("done", trackId = "t9")
        val d = downloads()
        d.start(t(7))
        d.start(ExternalTrack(8, "U", "Artista externo", "Disco externo"))
        advanceUntilIdle()
        assertEquals(1, played.size)
        assertEquals("«T» ya está en tu biblioteca", messages.flow.first())
    }

    @Test
    fun tocarUnaEnCursoNoLaPideOtraVez() = runTest {
        api.jobs += job("downloading")
        api.jobs += job("done", trackId = "t9")
        val d = downloads()
        d.start(t(7))
        runCurrent()
        d.start(t(7))
        advanceUntilIdle()
        assertEquals(1, api.calls.count { it == "startDownload:7" })
        assertEquals(1, played.size)
    }

    @Test
    fun laQueFallaAvisaConElError() = runTest {
        api.jobs += job("failed", error = "Sin resultados")
        val d = downloads()
        d.start(t(7))
        advanceUntilIdle()
        assertTrue(played.isEmpty())
        assertEquals("No se ha podido descargar «T». Sin resultados", messages.flow.first())
        assertEquals(0, changed)
        assertTrue(d.jobs.value.isEmpty())
    }

    @Test
    fun laQueFallaSinErrorAvisaSinEl() = runTest {
        api.jobs += job("failed")
        downloads().start(t(7))
        advanceUntilIdle()
        assertEquals("No se ha podido descargar «T».", messages.flow.first())
    }

    @Test
    fun sinRedAvisaConElMensaje() = runTest {
        api.failing = true
        val d = downloads()
        d.start(t(7))
        advanceUntilIdle()
        // El texto de la excepción de red (a menudo en inglés) no se enseña.
        assertEquals("No se ha podido descargar «T».", messages.flow.first())
        assertTrue(d.jobs.value.isEmpty())
        // Tras el fallo se puede volver a pedir.
        api.failing = false
        d.start(t(7))
        advanceUntilIdle()
        assertEquals(2, api.calls.count { it == "startDownload:7" })
    }

    @Test
    fun unFalloDeRedAlPreguntarSeReintenta() = runTest {
        api.jobs += job("downloading")
        api.jobs += job("done", trackId = "t9")
        api.downloadJobErrors += IOException("timeout")
        api.downloadJobErrors += IOException("Unable to resolve host")
        val d = downloads()
        d.start(t(7))
        advanceUntilIdle()
        assertEquals(listOf(listOf(trackOf("t9"))), played)
        assertEquals(4, api.calls.count { it.startsWith("downloadJob") })
    }

    @Test
    fun tresFallosDeRedSeguidosLaDejan() = runTest {
        api.jobs += job("downloading")
        repeat(3) { api.downloadJobErrors += IOException("timeout") }
        val d = downloads()
        d.start(t(7))
        advanceUntilIdle()
        assertEquals(3, api.calls.count { it.startsWith("downloadJob") })
        assertEquals("No se ha podido descargar «T».", messages.flow.first())
        assertTrue(played.isEmpty())
        assertTrue(d.jobs.value.isEmpty())
    }

    @Test
    fun unErrorDelServidorLaDejaEnseguidaConSuMensaje() = runTest {
        api.downloadJobErrors += ApiException(500, "El servidor no responde")
        val d = downloads()
        d.start(t(7))
        advanceUntilIdle()
        assertEquals(1, api.calls.count { it.startsWith("downloadJob") })
        assertEquals("No se ha podido descargar «T». El servidor no responde", messages.flow.first())
    }

    @Test
    fun describeCadaEstado() {
        assertEquals("En cola…", describe(job("queued")))
        assertEquals("Buscando en YouTube…", describe(job("searching")))
        assertEquals("Descargando… 43 %", describe(job("downloading", progress = 42.6)))
        assertEquals("Descargando… 0 %", describe(job("downloading")))
        assertEquals("Guardando en tu biblioteca…", describe(job("tagging")))
        assertEquals("", describe(job("done")))
    }

    @Test
    fun aVolverATocarUnaEnCursoNoPasaASerLaUltima() = runTest {
        api.jobs += job("downloading")
        api.jobs += job("done", trackId = "t9")
        val d = downloads()
        d.start(t(7))
        d.start(ExternalTrack(8, "U", "Artista externo", "Disco externo"))
        runCurrent()
        d.start(t(7))
        advanceUntilIdle()
        assertEquals(1, played.size)
        assertEquals(1, api.calls.count { it == "startDownload:7" })
        // La 7 acaba primero (se pidió antes) y no suena: la última pedida es la 8.
        assertEquals("«T» ya está en tu biblioteca", messages.flow.first())
    }

    @Test
    fun sinActividadAbiertaAlAcabarSoloAvisa() = runTest {
        api.jobs += job("downloading")
        api.jobs += job("done", trackId = "t9")
        val d = downloads()
        d.start(t(7))
        runCurrent()
        attached = null
        advanceUntilIdle()
        assertTrue(played.isEmpty())
        assertEquals("«T» ya está en tu biblioteca", messages.flow.first())
        assertEquals(1, changed)
    }

    @Test
    fun conOtraActividadComparaLaCancionDeAhora() = runTest {
        player.state.value = NowPlaying(trackOf("t2"), isPlaying = true)
        api.jobs += job("downloading")
        api.jobs += job("done", trackId = "t9")
        val d = downloads()
        d.start(t(7))
        runCurrent()
        // Se gira el móvil: mandos nuevos, la misma canción sonando.
        val other = FakePlayerControls().apply { state.value = NowPlaying(trackOf("t2"), isPlaying = true) }
        attach(other)
        advanceUntilIdle()
        assertEquals(listOf(listOf(trackOf("t9"))), played)
    }

    @Test
    fun conOtraActividadYOtraCancionNoSuena() = runTest {
        api.jobs += job("downloading")
        api.jobs += job("done", trackId = "t9")
        val d = downloads()
        d.start(t(7))
        runCurrent()
        val other = FakePlayerControls().apply { state.value = NowPlaying(trackOf("t5"), isPlaying = true) }
        attach(other)
        advanceUntilIdle()
        assertTrue(played.isEmpty())
        assertEquals("«T» ya está en tu biblioteca", messages.flow.first())
    }

    @Test
    fun resetCortaLasDescargasEnCurso() = runTest {
        api.jobs += job("downloading")
        api.jobs += job("done", trackId = "t9")
        val d = downloads()
        d.start(t(7))
        runCurrent()
        assertEquals(1, d.jobs.value.size)
        d.reset()
        assertTrue(d.jobs.value.isEmpty())
        advanceUntilIdle()
        assertTrue(played.isEmpty())
        assertEquals(0, changed)
        assertTrue(api.calls.none { it.startsWith("downloadJob") })
        // Se puede volver a pedir.
        d.start(t(7))
        advanceUntilIdle()
        assertEquals(2, api.calls.count { it == "startDownload:7" })
    }
}
