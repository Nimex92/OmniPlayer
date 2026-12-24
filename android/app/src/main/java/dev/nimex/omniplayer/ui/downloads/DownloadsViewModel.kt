package dev.nimex.omniplayer.ui.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.data.DownloadSummary
import dev.nimex.omniplayer.data.DownloadedCollection
import dev.nimex.omniplayer.data.OfflineLibrary
import dev.nimex.omniplayer.downloads.DownloadControls
import dev.nimex.omniplayer.ui.Messages
import dev.nimex.omniplayer.ui.attempt
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DownloadsState(
    val summary: DownloadSummary = DownloadSummary(0, 0, 0, 0),
    val collections: List<DownloadedCollection> = emptyList(),
    val failed: List<Track> = emptyList(),
    val useMobileData: Boolean = false,
) {
    val missing: Int get() = (summary.total - summary.done - summary.failed).coerceAtLeast(0)
}

/** Descargas y ajustes: lo descargado, lo que falta, lo fallido, el ajuste de datos y cerrar sesión. */
class DownloadsViewModel(
    private val downloads: DownloadControls,
    offline: OfflineLibrary,
    private val messages: Messages,
    /** Cierra la sesión fuera de esta pantalla (sigue aunque la pantalla desaparezca). */
    private val logoutAction: () -> Unit,
) : ViewModel() {
    val state: StateFlow<DownloadsState> = combine(
        downloads.progress,
        offline.collections,
        offline.failedTracks,
        downloads.useMobileData,
    ) { summary, collections, failed, mobile -> DownloadsState(summary, collections, failed, mobile) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DownloadsState())

    fun setUseMobileData(value: Boolean) {
        viewModelScope.launch { downloads.setUseMobileData(value) }
    }

    fun retry() {
        viewModelScope.launch {
            if (attempt { downloads.retry() } != null) messages.show("Reintentando las descargas")
        }
    }

    fun remove(key: String) {
        viewModelScope.launch { attempt { downloads.unmark(key) } }
    }

    fun removeAll() {
        viewModelScope.launch {
            if (attempt { downloads.removeAll() } != null) {
                messages.show("Descargas quitadas")
            } else {
                messages.show("No se han podido quitar las descargas.")
            }
        }
    }

    fun logout() = logoutAction()
}
