package dev.nimex.omniplayer.ui.collection

import dev.nimex.omniplayer.downloads.Downloads
import dev.nimex.omniplayer.likes.Likes
import dev.nimex.omniplayer.playback.FakeConnectivity
import dev.nimex.omniplayer.playlists.Playlists
import dev.nimex.omniplayer.ui.FakeDownloads
import dev.nimex.omniplayer.ui.FakeLibraryApi
import dev.nimex.omniplayer.ui.FakeOffline
import dev.nimex.omniplayer.ui.FakePendingLikeDao
import dev.nimex.omniplayer.ui.MainDispatcherRule
import dev.nimex.omniplayer.ui.Messages
import dev.nimex.omniplayer.ui.components.downloadedLabel
import dev.nimex.omniplayer.api.LibraryApi
import dev.nimex.omniplayer.api.Playlist
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MixViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val api = FakeLibraryApi()
    private val net = FakeConnectivity(true)
    private val downloads = FakeDownloads()
    private val messages = Messages()
    private val likes = Likes(api, FakePendingLikeDao(), net, active = { true })

    private fun vm() = CollectionViewModel(
        CollectionKind.MIX, null, api, net, FakeOffline(), downloads, likes, messages,
        playlists = Playlists(api, downloads, messages),
    )

    @Test fun nombreDeLaListaConDiaSinCeroYMesEnMinusculas() {
        assertEquals("Mix del 25 de diciembre", mixListName("2026-12-25"))
        assertEquals("Mix del 1 de marzo", mixListName("2026-03-01"))
    }

    @Test fun cargaTituloYCancionesDelMix() {
        val s = vm().state.value
        assertEquals("Tu mix del día", s.title)
        assertEquals("Lista", s.label)
        assertEquals(listOf("t1", "t2"), s.tracks.map { it.id })
        assertTrue(s.subtitle.startsWith("Lo que más escuchas y cosas parecidas de tu biblioteca. Cambia cada día."))
        assertTrue(s.subtitle.contains("2 canciones"))
        assertFalse(s.editable)
        assertEquals("mix", vm().key)
    }

    @Test fun mixVacioDejaLasCancionesVacias() {
        api.mixTracks = emptyList()
        val s = vm().state.value
        assertTrue(s.tracks.isEmpty())
        assertEquals(null, s.error)
    }

    @Test fun guardarComoListaLaCreaConTodasLasCancionesYLaAbre() {
        api.playlistDetail = dev.nimex.omniplayer.api.PlaylistDetail("new1", "Mix del 25 de diciembre", 0, 0, emptyList(), 1, 1, emptyList())
        val vm = vm()
        var created: String? = null
        vm.saveMixAsList { created = it }
        assertTrue("createPlaylist:Mix del 25 de diciembre" in api.calls)
        assertTrue("addToPlaylist:new1:t1,t2" in api.calls)
        assertEquals("new1", created)
    }

    @Test fun dosToquesSeguidosGuardanUnaSolaLista() {
        api.playlistDetail = dev.nimex.omniplayer.api.PlaylistDetail("new1", "Mix del 25 de diciembre", 0, 0, emptyList(), 1, 1, emptyList())
        val gate = CompletableDeferred<Unit>()
        val lenta = object : LibraryApi by api {
            override suspend fun createPlaylist(name: String): Playlist {
                gate.await()
                return api.createPlaylist(name)
            }
        }
        val vm = CollectionViewModel(
            CollectionKind.MIX, null, lenta, net, FakeOffline(), downloads, likes, messages,
            playlists = Playlists(lenta, downloads, messages),
        )
        val abiertas = mutableListOf<String>()
        vm.saveMixAsList { abiertas += it }
        vm.saveMixAsList { abiertas += it }
        gate.complete(Unit)
        assertEquals(listOf("new1"), abiertas)
        assertEquals(1, api.calls.count { it.startsWith("createPlaylist") })
        // Acabada la primera, se puede volver a guardar.
        vm.saveMixAsList { abiertas += it }
        assertEquals(2, api.calls.count { it.startsWith("createPlaylist") })
    }

    @Test fun claveYEtiquetaDeDescarga() {
        assertEquals("mix", Downloads.MIX)
        assertEquals("Lista", downloadedLabel("mix"))
    }
}
