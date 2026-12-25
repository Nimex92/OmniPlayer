package dev.nimex.omniplayer.playlists

import dev.nimex.omniplayer.api.ApiException
import dev.nimex.omniplayer.api.Playlist
import dev.nimex.omniplayer.api.PlaylistDetail
import dev.nimex.omniplayer.api.PlaylistEntry
import dev.nimex.omniplayer.ui.FakeDownloads
import dev.nimex.omniplayer.ui.FakeLibraryApi
import dev.nimex.omniplayer.ui.Messages
import dev.nimex.omniplayer.ui.track
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistsTest {
    private val api = FakeLibraryApi()
    private val downloads = FakeDownloads()
    private val messages = Messages()
    private val playlists = Playlists(api, downloads, messages)

    private fun lista(name: String) = Playlist("x", name, 0, 0, emptyList(), 1, 1)

    private fun detail() = PlaylistDetail(
        "pl1", "L", 1, 180_000, listOf("t1"), 1, 1, entries = listOf(PlaylistEntry(1, track("t1"), 1)),
    )

    @Test
    fun nombreNuevoUsaElPrimerNumeroLibre() {
        assertEquals("Mi lista n.º 1", nextPlaylistName(emptyList()))
        assertEquals("Mi lista n.º 3", nextPlaylistName(listOf(lista("Mi lista n.º 2"))))
        assertEquals("Mi lista n.º 4", nextPlaylistName(listOf(lista("A"), lista("Mi lista n.º 3"))))
    }

    @Test
    fun crearSinNombreUsaElSiguienteYRefresca() = runBlocking {
        assertEquals("Mi lista n.º 1", playlists.create()?.name)
        assertEquals(listOf("createPlaylist:Mi lista n.º 1", "playlists"), api.calls.takeLast(2))
    }

    @Test
    fun anadirUnaAvisaEnSingularYVariasEnPlural() = runBlocking {
        api.playlistDetail = detail()
        playlists.addTracks("pl1", "L", listOf(track("t2")))
        assertEquals("Añadida a «L»", messages.flow.first())
        playlists.addTracks("pl1", "L", listOf(track("t3"), track("t4")))
        assertEquals("Añadidas 2 canciones a «L»", messages.flow.first())
        assertEquals(listOf("playlist:pl1", "playlist:pl1"), downloads.refreshes)
    }

    @Test
    fun borrarQuitaLaDescargaYAvisa() = runBlocking {
        assertTrue(playlists.delete("pl1"))
        assertTrue("playlist:pl1" in downloads.unmarks)
        assertEquals("Lista borrada", messages.flow.first())
    }

    @Test
    fun sinRedAvisaYDevuelveNull() = runBlocking {
        api.failing = true
        assertNull(playlists.create())
        assertEquals("No se ha podido guardar el cambio. Comprueba la conexión.", messages.flow.first())
    }

    @Test
    fun errorDelServidorEnsenaSuMensaje() = runBlocking {
        api.failure = ApiException(400, "El nombre es demasiado largo.")
        assertNull(playlists.create("x"))
        assertEquals("El nombre es demasiado largo.", messages.flow.first())
    }

    @Test
    fun crearSinNombreTrasArranqueEnFrioNoRepiteNombre() = runBlocking {
        api.myLists = listOf(lista("Mi lista n.º 1"))
        // `mine` aún está vacía: sin leer antes saldría «Mi lista n.º 1», que ya existe.
        assertEquals("Mi lista n.º 2", playlists.create()?.name)
    }

    @Test
    fun anadirAvisaALasPantallasAbiertasConLaListaCompleta() = runBlocking {
        api.playlistDetail = detail()
        var got: PlaylistDetail? = null
        val job = launch(start = CoroutineStart.UNDISPATCHED) { got = playlists.changed.first() }
        playlists.addTracks("pl1", "L", listOf(track("t2")))
        yield()
        assertEquals(listOf(1L, 2L), got?.entries?.map { it.id })
        job.cancel()
    }

    @Test
    fun siFallaAnadirNoAvisa() = runBlocking {
        api.playlistDetail = detail()
        api.failingOn += "addToPlaylist"
        var got: PlaylistDetail? = null
        val job = launch(start = CoroutineStart.UNDISPATCHED) { got = playlists.changed.first() }
        assertNull(playlists.addTracks("pl1", "L", listOf(track("t2"))))
        assertNull(got)
        job.cancel()
    }

    @Test
    fun borrarAunqueFalleQuitarLaDescargaVaBien() = runBlocking {
        downloads.failingUnmark = true
        assertTrue(playlists.delete("pl1"))
        assertEquals("Lista borrada", messages.flow.first())
    }
}
