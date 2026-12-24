package dev.nimex.omniplayer.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.nimex.omniplayer.api.ApiException
import dev.nimex.omniplayer.api.LibraryApi
import dev.nimex.omniplayer.api.MyProfile
import dev.nimex.omniplayer.api.Playlist
import dev.nimex.omniplayer.api.TopArtist
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.playback.Connectivity
import dev.nimex.omniplayer.ui.Messages
import dev.nimex.omniplayer.ui.attempt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Lo más grande que acepta el servidor para una foto. */
const val MAX_AVATAR_BYTES = 10 * 1024 * 1024

data class ProfileState(
    val profile: MyProfile? = null,
    val topArtists: List<TopArtist> = emptyList(),
    val topTracks: List<Track> = emptyList(),
    val loading: Boolean = false,
    val offline: Boolean = false,
    val error: String? = null,
    val saving: Boolean = false,
    /** Tus listas que has hecho públicas. */
    val publicPlaylists: List<Playlist> = emptyList(),
)

/** Tu perfil: con red, lo del servidor; sin red no se pide nada (la pantalla enseña la cuenta guardada). */
class ProfileViewModel(
    private val api: LibraryApi,
    private val connectivity: Connectivity,
    private val messages: Messages,
    /** Avisa de un perfil nuevo para guardarlo en la sesión (nombre y foto de la cuenta). */
    private val onChanged: (MyProfile) -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow(ProfileState())
    val state: StateFlow<ProfileState> = _state.asStateFlow()
    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            connectivity.online.collect { online ->
                if (online) {
                    _state.update { it.copy(offline = false) }
                    load()
                } else {
                    loadJob?.cancel()
                    _state.update { it.copy(offline = true, loading = false, error = null) }
                }
            }
        }
    }

    fun load() {
        if (!connectivity.online.value) return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val profile = async { attempt { api.myProfile() } }
            val artists = async { attempt { api.topArtists() } }
            val tracks = async { attempt { api.topTracks() } }
            val lists = async { attempt { api.playlists() } }
            val p = profile.await()
            val a = artists.await()
            val t = tracks.await()
            val l = lists.await()
            _state.update {
                it.copy(
                    loading = false,
                    error = if (p == null) "No se ha podido cargar tu perfil." else null,
                    profile = p ?: it.profile,
                    topArtists = a ?: it.topArtists,
                    topTracks = t ?: it.topTracks,
                    publicPlaylists = l?.filter { pl -> pl.isPublic } ?: it.publicPlaylists,
                )
            }
        }
    }

    fun rename(name: String) = save("No se ha podido guardar el nombre.") { api.updateName(name.trim()) }

    fun uploadAvatar(bytes: ByteArray, mimeType: String) {
        if (bytes.size > MAX_AVATAR_BYTES) {
            messages.show("La foto no puede pasar de 10 MB.")
            return
        }
        save("No se ha podido cambiar la foto.") { api.uploadAvatar(bytes, mimeType) }
    }

    fun removeAvatar() = save("No se ha podido quitar la foto.") { api.removeAvatar() }

    private fun save(failure: String, call: suspend () -> MyProfile) {
        if (!connectivity.online.value) {
            messages.show("Sin conexión.")
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(saving = true) }
            try {
                val p = call()
                _state.update { it.copy(profile = p, saving = false) }
                onChanged(p)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                _state.update { it.copy(saving = false) }
                messages.show(e.message?.takeIf { it.isNotBlank() } ?: failure)
            } catch (e: Exception) {
                _state.update { it.copy(saving = false) }
                messages.show(failure)
            }
        }
    }
}
