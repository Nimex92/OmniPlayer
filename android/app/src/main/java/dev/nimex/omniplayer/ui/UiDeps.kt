package dev.nimex.omniplayer.ui

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import dev.nimex.omniplayer.discover.ExternalDownloads
import dev.nimex.omniplayer.discover.ExternalPlay
import dev.nimex.omniplayer.discover.PreviewPlayer
import dev.nimex.omniplayer.api.MyProfile
import dev.nimex.omniplayer.api.LibraryApi
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.data.OfflineLibrary
import dev.nimex.omniplayer.devices.RemoteLink
import dev.nimex.omniplayer.downloads.DownloadControls
import dev.nimex.omniplayer.likes.Likes
import dev.nimex.omniplayer.playback.Connectivity
import dev.nimex.omniplayer.playlists.Playlists
import dev.nimex.omniplayer.ui.search.SearchSettings

/** Lo que las pantallas necesitan, pasado desde la raíz (sin Hilt). */
class UiDeps(
    val api: LibraryApi,
    val connectivity: Connectivity,
    val offline: OfflineLibrary,
    val downloads: DownloadControls,
    val likes: Likes,
    val playlists: Playlists,
    val messages: Messages,
    val player: PlayerControls,
    /** URL de la portada de una canción (null si aún no hay servidor). */
    val coverUrl: (String) -> String?,
    /** URL de la foto de un artista de Deezer (null si aún no hay servidor). */
    val externalPictureUrl: (Long) -> String?,
    /** URL de la portada de una canción de Deezer (null si aún no hay servidor). */
    val externalCoverUrl: (Long) -> String?,
    /** Pone una cola a sonar (sin red, solo lo descargado; avisa si no se puede). */
    val play: (tracks: List<Track>, start: Int, shuffle: Boolean, tapped: Boolean) -> Unit,
    /** ♥ fuera de una pantalla con `ViewModel` propio (búsqueda, reproductor). */
    val likeToggle: (trackId: String, liked: Boolean) -> Unit,
    /** Pone a sonar la radio de una canción. */
    val radio: (Track) -> Unit,
    /** Trabajo que sigue aunque se cierre la pantalla (♥). */
    val appScope: CoroutineScope,
    /** Cierra la sesión (borra las descargas). */
    val logout: () -> Unit,
    /** Con quién se ha entrado (null si no hay sesión); cambia si se edita el perfil. */
    val account: StateFlow<Account?>,
    /** URL de la foto de una persona (null si aún no hay servidor). */
    val avatarUrl: (userId: String, version: Long) -> String?,
    /** Guarda en la sesión el nombre y la foto nuevos de la cuenta. */
    val onProfileChanged: (MyProfile) -> Unit,
    /** Canal de dispositivos: quién suena, el selector «Dispositivos» y las órdenes al que suena. */
    val devices: RemoteLink,
    /** Fragmentos de 30 s de la música de fuera. */
    val preview: PreviewPlayer,
    /** Descargas de fuera en curso (administradores). */
    val externalDownloads: ExternalDownloads,
    /** El ▶ de una canción de fuera: la tuya, descargarla o su fragmento. */
    val externalPlay: ExternalPlay,
    /** Avisa cuando la biblioteca cambia: lo que dependa de ella se vuelve a pedir. */
    val libraryChanged: SharedFlow<Unit>,
    /** Ámbito elegido en el buscador. */
    val searchSettings: SearchSettings,
)

/** La cuenta con la sesión iniciada: id, nombre, correo, servidor (sin «https://») y versión de la foto. */
data class Account(
    val id: String,
    val name: String,
    val email: String,
    val server: String,
    val avatarVersion: Long? = null,
    val role: String = "user",
) {
    val isAdmin: Boolean get() = role == "admin"
}

val LocalDeps = staticCompositionLocalOf<UiDeps> { error("Falta UiDeps") }
