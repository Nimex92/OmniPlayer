package dev.nimex.omniplayer.ui.components

import dev.nimex.omniplayer.ui.track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class TrackMenuTest {
    private fun opciones(
        online: Boolean = true,
        downloaded: Boolean = false,
        album: Boolean = true,
        artist: Boolean = true,
    ) = trackOptions(
        track("t1"), online, downloaded, onRadio = {},
        onOpenAlbum = { _: String -> }.takeIf { album },
        onOpenArtist = { _: String -> }.takeIf { artist },
        onDownload = {},
    )

    @Test
    fun conRedEstanTodasEnOrden() {
        assertEquals(
            listOf("Iniciar radio", "Ir al álbum", "Ir al artista", "Descargar esta canción"),
            opciones().map { it.label },
        )
    }

    @Test
    fun sinRedSoloNavegar() {
        assertEquals(listOf("Ir al álbum", "Ir al artista"), opciones(online = false).map { it.label })
    }

    @Test
    fun enElAlbumNoSaleIrAlAlbum() {
        assertEquals(
            listOf("Iniciar radio", "Ir al artista", "Descargar esta canción"),
            opciones(album = false).map { it.label },
        )
    }

    @Test
    fun descargadaSaleDesactivada() {
        val d = opciones(downloaded = true).last()
        assertEquals("Ya está descargada", d.label)
        assertFalse(d.enabled)
    }
}
