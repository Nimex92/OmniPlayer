package dev.nimex.omniplayer.ui.library

import dev.nimex.omniplayer.api.Playlist
import dev.nimex.omniplayer.api.PlaylistOwner
import dev.nimex.omniplayer.playback.FakeConnectivity
import dev.nimex.omniplayer.ui.FakeDownloads
import dev.nimex.omniplayer.ui.FakeLibraryApi
import dev.nimex.omniplayer.ui.MainDispatcherRule
import dev.nimex.omniplayer.ui.Messages
import dev.nimex.omniplayer.playlists.Playlists
import dev.nimex.omniplayer.api.LibraryApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LibraryViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val api = FakeLibraryApi()
    private val saved = Playlist("pl2", "Ruta", 4, 1, listOf("t1"), 1, 1, owner = PlaylistOwner("u2", "Ana"), saved = true)

    private fun playlists() = Playlists(api, FakeDownloads(), Messages())

    @Test
    fun crearAbreLaListaNueva() {
        val vm = LibraryViewModel(api, FakeConnectivity(true), playlists())
        var abierta: String? = null
        vm.create { abierta = it }
        assertEquals("new1", abierta)
        assertTrue("createPlaylist:Mi lista n.º 1" in api.calls)
    }

    @Test
    fun listaCreadaApareceSinRecargar() {
        val vm = LibraryViewModel(api, FakeConnectivity(true), playlists())
        assertTrue(vm.state.value.playlists.isEmpty())
        api.myLists = listOf(Playlist("new1", "Mi lista n.º 1", 0, 0, emptyList(), 1, 1))
        vm.create { }
        assertEquals(listOf("new1"), vm.state.value.playlists.map { it.id })
    }

    @Test
    fun cargaArtistasYAlbumesAunqueLasListasYaEstenLeidas() = runBlocking {
        val pl = playlists()
        api.myLists = listOf(Playlist("p1", "Una", 0, 0, emptyList(), 1, 1))
        pl.refresh()
        val vm = LibraryViewModel(api, FakeConnectivity(true), pl)
        assertEquals(listOf("al1"), vm.state.value.albums.map { it.id })
    }

    @Test
    fun dosToquesSeguidosCreanUnaSolaLista() {
        val gate = CompletableDeferred<Unit>()
        val lenta = object : LibraryApi by api {
            override suspend fun createPlaylist(name: String): Playlist {
                gate.await()
                return api.createPlaylist(name)
            }
        }
        val vm = LibraryViewModel(lenta, FakeConnectivity(true), Playlists(lenta, FakeDownloads(), Messages()))
        val abiertas = mutableListOf<String>()
        vm.create { abiertas += it }
        vm.create { abiertas += it }
        gate.complete(Unit)
        assertEquals(listOf("new1"), abiertas)
        assertEquals(1, api.calls.count { it.startsWith("createPlaylist") })
    }

    @Test
    fun laBibliotecaIncluyeLasListasGuardadas() {
        api.savedLists = listOf(saved)
        val vm = LibraryViewModel(api, FakeConnectivity(true), playlists())
        assertEquals(listOf("pl2"), vm.state.value.saved.map { it.id })
        assertTrue("savedPlaylists" in api.calls)
    }

    @Test
    fun siSoloFallaLoGuardadoElRestoSePintaSinError() {
        api.savedLists = listOf(saved)
        api.failingOn += "savedPlaylists"
        val vm = LibraryViewModel(api, FakeConnectivity(true), playlists())
        val s = vm.state.value
        assertTrue(s.saved.isEmpty())
        assertEquals(listOf("al1"), s.albums.map { it.id })
        assertNull(s.error)
    }
}
