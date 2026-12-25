package dev.nimex.omniplayer.ui.discover

import dev.nimex.omniplayer.ui.FakeLibraryApi
import dev.nimex.omniplayer.ui.MainDispatcherRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class ExternalArtistViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val api = FakeLibraryApi()

    @Test
    fun cargaElArtistaYSusCanciones() {
        val s = ExternalArtistViewModel(42, api).state.value
        assertEquals(listOf("externalArtist:42"), api.calls.filter { it.startsWith("externalArtist") })
        assertEquals("Artista externo", s.artist?.name)
        assertEquals(1, s.tracks.size)
        assertFalse(s.loading)
        assertNull(s.error)
    }

    @Test
    fun siFallaLaRedDaErrorYReintentarLoCarga() {
        api.failing = true
        val vm = ExternalArtistViewModel(42, api)
        assertNotNull(vm.state.value.error)
        assertNull(vm.state.value.artist)
        api.failing = false
        vm.load()
        assertNull(vm.state.value.error)
        assertEquals("Artista externo", vm.state.value.artist?.name)
    }
}
