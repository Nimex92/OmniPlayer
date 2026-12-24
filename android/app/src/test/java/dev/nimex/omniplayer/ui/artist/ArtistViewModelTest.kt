package dev.nimex.omniplayer.ui.artist

import dev.nimex.omniplayer.likes.Likes
import dev.nimex.omniplayer.playback.FakeConnectivity
import dev.nimex.omniplayer.ui.FakeDownloads
import dev.nimex.omniplayer.ui.FakeLibraryApi
import dev.nimex.omniplayer.ui.FakeOffline
import dev.nimex.omniplayer.ui.FakePendingLikeDao
import dev.nimex.omniplayer.ui.MainDispatcherRule
import dev.nimex.omniplayer.ui.Messages
import dev.nimex.omniplayer.ui.track
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ArtistViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val api = FakeLibraryApi()
    private val net = FakeConnectivity(true)
    private val downloads = FakeDownloads()
    private val messages = Messages()

    private fun vm() = ArtistViewModel(
        "ar1", api, net, FakeOffline(), Likes(api, FakePendingLikeDao(), net, active = { true }), downloads, messages,
    )

    @Test
    fun descargarUnaCancionDelArtista() = runBlocking {
        vm().downloadTrack(track("t9"))
        assertEquals(listOf(Triple("track:t9", "Canción t9", "t9")), downloads.marks)
        assertEquals("Descargando «Canción t9»", messages.flow.first())
    }

    @Test
    fun descargarSinRedAvisa() = runBlocking {
        downloads.failing = true
        vm().downloadTrack(track("t9"))
        assertEquals("No se ha podido descargar. Comprueba la conexión.", messages.flow.first())
    }
}
