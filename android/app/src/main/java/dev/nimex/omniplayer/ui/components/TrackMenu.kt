package dev.nimex.omniplayer.ui.components

import androidx.compose.ui.graphics.vector.ImageVector
import dev.nimex.omniplayer.api.Track

/** Una opción del «⋯» de una canción. */
data class MenuOption(
    val label: String,
    val icon: ImageVector,
    val enabled: Boolean = true,
    val danger: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * Opciones comunes, en este orden: Iniciar radio, Ir al álbum, Ir al artista, Descargar.
 * Sin red solo se ofrece navegar. Con [onOpenAlbum] / [onOpenArtist] a null (ya se está en esa pantalla)
 * o [onDownload] a null, esa opción no sale.
 */
fun trackOptions(
    track: Track,
    online: Boolean,
    downloaded: Boolean,
    onRadio: (Track) -> Unit,
    onOpenAlbum: ((String) -> Unit)?,
    onOpenArtist: ((String) -> Unit)?,
    onDownload: ((Track) -> Unit)?,
): List<MenuOption> = buildList {
    if (online) add(MenuOption("Iniciar radio", OmniIcons.Radio) { onRadio(track) })
    if (onOpenAlbum != null) add(MenuOption("Ir al álbum", OmniIcons.Album) { onOpenAlbum(track.albumId) })
    if (onOpenArtist != null) add(MenuOption("Ir al artista", OmniIcons.Artist) { onOpenArtist(track.artistId) })
    if (online && onDownload != null) {
        add(
            MenuOption(
                if (downloaded) "Ya está descargada" else "Descargar esta canción", OmniIcons.Download,
                enabled = !downloaded,
            ) { onDownload(track) },
        )
    }
}
