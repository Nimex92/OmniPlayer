package dev.nimex.omniplayer.ui.library

import dev.nimex.omniplayer.api.Playlist
import dev.nimex.omniplayer.api.PlaylistOwner
import dev.nimex.omniplayer.playback.FakeConnectivity
import dev.nimex.omniplayer.ui.FakeLibraryApi
import dev.nimex.omniplayer.ui.MainDispatcherRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LibraryViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val api = FakeLibraryApi()
    private val saved = Playlist("pl2", "Ruta", 4, 1, listOf("t1"), 1, 1, owner = PlaylistOwner("u2", "Ana"), saved = true)

    @Test
    fun laBibliotecaIncluyeLasListasGuardadas() {
        api.savedLists = listOf(saved)
        val vm = LibraryViewModel(api, FakeConnectivity(true))
        assertEquals(listOf("pl2"), vm.state.value.saved.map { it.id })
        assertTrue("savedPlaylists" in api.calls)
    }

    @Test
    fun siSoloFallaLoGuardadoElRestoSePintaSinError() {
        api.savedLists = listOf(saved)
        api.failingOn += "savedPlaylists"
        val vm = LibraryViewModel(api, FakeConnectivity(true))
        val s = vm.state.value
        assertTrue(s.saved.isEmpty())
        assertEquals(listOf("al1"), s.albums.map { it.id })
        assertNull(s.error)
    }
}
