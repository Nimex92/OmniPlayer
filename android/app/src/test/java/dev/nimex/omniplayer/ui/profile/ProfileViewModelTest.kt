package dev.nimex.omniplayer.ui.profile

import dev.nimex.omniplayer.api.MyProfile
import dev.nimex.omniplayer.playback.FakeConnectivity
import dev.nimex.omniplayer.ui.FakeLibraryApi
import dev.nimex.omniplayer.ui.MainDispatcherRule
import dev.nimex.omniplayer.ui.Messages
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ProfileViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val api = FakeLibraryApi()
    private val messages = Messages()
    private val changed = mutableListOf<MyProfile>()

    private fun vm(online: Boolean = true) =
        ProfileViewModel(api, FakeConnectivity(online), messages) { changed += it }

    @Test
    fun conRedCargaPerfilArtistasYCanciones() {
        val s = vm().state.value
        assertEquals("Ana", s.profile?.name)
        assertTrue(api.calls.containsAll(listOf("myProfile", "topArtists", "topTracks")))
        assertFalse(s.offline)
        assertNull(s.error)
    }

    @Test
    fun renombrarLlamaAlServidorYAvisaDelPerfilNuevo() {
        val vm = vm()
        vm.rename("Lucía")
        assertTrue("updateName:Lucía" in api.calls)
        assertEquals("Lucía", changed.single().name)
        assertEquals("Lucía", vm.state.value.profile?.name)
        assertFalse(vm.state.value.saving)
    }

    @Test
    fun unaFotoDeMasDeDiezMegasNoSeSube() {
        val vm = vm()
        vm.uploadAvatar(ByteArray(11 * 1024 * 1024), "image/jpeg")
        assertTrue(api.calls.none { it.startsWith("uploadAvatar") })
        val msg = runBlocking { withTimeout(1_000) { messages.flow.first() } }
        assertEquals("La foto no puede pasar de 10 MB.", msg)
    }

    @Test
    fun subirYQuitarLaFotoAvisanDelPerfil() {
        val vm = vm()
        vm.uploadAvatar(ByteArray(10), "image/png")
        assertEquals(1L, changed.last().avatarVersion)
        vm.removeAvatar()
        assertNull(changed.last().avatarVersion)
        assertEquals(2, changed.size)
    }

    @Test
    fun sinRedNoLlamaAlServidorYNoEsUnError() {
        api.failing = true
        val s = vm(online = false).state.value
        assertTrue(api.calls.isEmpty())
        assertTrue(s.offline)
        assertNull(s.error)
        assertNull(s.profile)
    }
}
