package dev.nimex.omniplayer.ui

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CoroutineScope
import dev.nimex.omniplayer.api.LibraryApi
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.data.OfflineLibrary
import dev.nimex.omniplayer.downloads.DownloadControls
import dev.nimex.omniplayer.likes.Likes
import dev.nimex.omniplayer.playback.Connectivity

/** Lo que las pantallas necesitan, pasado desde la raíz (sin Hilt). */
class UiDeps(
    val api: LibraryApi,
    val connectivity: Connectivity,
    val offline: OfflineLibrary,
    val downloads: DownloadControls,
    val likes: Likes,
    val messages: Messages,
    val player: PlayerControls,
    /** URL de la portada de una canción (null si aún no hay servidor). */
    val coverUrl: (String) -> String?,
    /** Pone una cola a sonar (sin red, solo lo descargado; avisa si no se puede). */
    val play: (tracks: List<Track>, start: Int, shuffle: Boolean, tapped: Boolean) -> Unit,
    /** ♥ fuera de una pantalla con `ViewModel` propio (búsqueda, reproductor). */
    val likeToggle: (trackId: String, liked: Boolean) -> Unit,
    /** Trabajo que sigue aunque se cierre la pantalla (♥). */
    val appScope: CoroutineScope,
    /** Cierra la sesión (borra las descargas). */
    val logout: () -> Unit,
    /** Con quién se ha entrado, para «Tu cuenta» en los ajustes. */
    val account: Account? = null,
)

/** La cuenta con la sesión iniciada: nombre, correo y servidor (sin «https://»). */
data class Account(val name: String, val email: String, val server: String)

val LocalDeps = staticCompositionLocalOf<UiDeps> { error("Falta UiDeps") }
