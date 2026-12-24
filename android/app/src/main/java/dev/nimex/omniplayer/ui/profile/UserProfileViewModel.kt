package dev.nimex.omniplayer.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.nimex.omniplayer.api.ApiException
import dev.nimex.omniplayer.api.LibraryApi
import dev.nimex.omniplayer.api.UserProfile
import dev.nimex.omniplayer.playback.Connectivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UserProfileState(
    val profile: UserProfile? = null,
    val loading: Boolean = false,
    val offline: Boolean = false,
    val error: String? = null,
)

/** El perfil de otra persona: su nombre, su foto y sus listas públicas. Solo con red. */
class UserProfileViewModel(
    private val id: String,
    private val api: LibraryApi,
    private val connectivity: Connectivity,
) : ViewModel() {
    private val _state = MutableStateFlow(UserProfileState())
    val state: StateFlow<UserProfileState> = _state.asStateFlow()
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
            try {
                val p = api.userProfile(id)
                _state.update { it.copy(loading = false, profile = p) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                _state.update { it.copy(loading = false, error = e.message ?: "No existe esa persona.") }
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = "No se ha podido cargar el perfil.") }
            }
        }
    }
}
