package dev.nimex.omniplayer.ui

import dev.nimex.omniplayer.api.ApiException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.Executors

class RadioTest {
    private val api = FakeLibraryApi()
    private val messages = Messages()

    /** Hace de hilo principal: el reproductor de Android solo admite llamadas desde él. */
    private val mainExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "principal") }
    private val main = mainExecutor.asCoroutineDispatcher()

    private var playedOn: String? = null
    private var played: List<String>? = null
    private val play: (List<dev.nimex.omniplayer.api.Track>) -> Unit = { tracks ->
        // Sin el « @coroutine#N» que añaden las corrutinas en modo depuración.
        playedOn = Thread.currentThread().name.substringBefore(" @")
        played = tracks.map { it.id }
    }

    @After
    fun tearDown() = mainExecutor.shutdown()

    @Test
    fun reproduceEnElHiloPrincipalAunqueSeLanceDesdeUnHiloDeFondo() = runBlocking {
        // Como en la app: appScope corre en Dispatchers.IO.
        withContext(Dispatchers.IO) { startRadio(track("t1"), api, messages, main, play) }
        assertEquals(listOf("r1", "r2"), played)
        assertEquals("principal", playedOn)
    }

    @Test
    fun errorDelServidorEnsenaSuMensaje() = runBlocking {
        api.failure = ApiException(404, "No existe esa canción.")
        startRadio(track("t1"), api, messages, main, play)
        assertNull(played)
        assertEquals("No existe esa canción.", messages.flow.first())
    }

    @Test
    fun sinRedAvisaDeLaRadio() = runBlocking {
        api.failing = true
        startRadio(track("t1"), api, messages, main, play)
        assertNull(played)
        assertEquals("No se ha podido poner la radio. Comprueba la conexión.", messages.flow.first())
    }

    @Test
    fun radioVaciaAvisa() = runBlocking {
        api.radioTracks = emptyList()
        startRadio(track("t1"), api, messages, main, play)
        assertNull(played)
        assertEquals("No hay canciones para esta radio.", messages.flow.first())
    }
}
