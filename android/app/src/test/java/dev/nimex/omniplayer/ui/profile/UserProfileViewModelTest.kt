package dev.nimex.omniplayer.ui.profile

import dev.nimex.omniplayer.playback.FakeConnectivity
import dev.nimex.omniplayer.ui.FakeLibraryApi
import dev.nimex.omniplayer.ui.MainDispatcherRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class UserProfileViewModelTest {
    @get:Rule val main = MainDispatcherRule()
    private val api = FakeLibraryApi()

    @Test
    fun conRedCargaLaPersona() {
        val s = UserProfileViewModel("u9", api, FakeConnectivity(true)).state.value
        assertEquals("u9", s.profile?.id)
        assertTrue("userProfile:u9" in api.calls)
    }

    @Test
    fun sinRedNoPideNada() {
        val s = UserProfileViewModel("u9", api, FakeConnectivity(false)).state.value
        assertTrue(s.offline)
        assertNull(s.profile)
        assertTrue(api.calls.isEmpty())
    }
}
