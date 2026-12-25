package dev.nimex.omniplayer.ui.discover

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.nimex.omniplayer.ui.LocalDeps
import dev.nimex.omniplayer.ui.components.BackBar
import dev.nimex.omniplayer.ui.components.ErrorBox
import dev.nimex.omniplayer.ui.components.ExternalImage
import dev.nimex.omniplayer.ui.components.ExternalTrackRow
import dev.nimex.omniplayer.ui.components.Loading
import dev.nimex.omniplayer.ui.theme.OmniColors
import java.text.NumberFormat
import java.util.Locale

/** Artista de Deezer que no está en tu biblioteca. */
@Composable
fun ExternalArtistScreen(deezerId: Long, onBack: () -> Unit) {
    val deps = LocalDeps.current
    val vm: ExternalArtistViewModel = viewModel(key = "fuera-$deezerId") { ExternalArtistViewModel(deezerId, deps.api) }
    val s by vm.state.collectAsStateWithLifecycle()
    val account by deps.account.collectAsStateWithLifecycle()

    // Al salir de la pantalla se para el fragmento.
    DisposableEffect(Unit) { onDispose { deps.preview.stop() } }

    LazyColumn(Modifier.fillMaxSize().testTag("artista-fuera")) {
        item(key = "atras") { BackBar(onBack) }
        if (s.loading) item(key = "cargando") { Loading() }
        s.error?.let { item(key = "error") { ErrorBox(it, onRetry = vm::load) } }
        val artist = s.artist ?: return@LazyColumn
        item(key = "cabecera") {
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ExternalImage(deps.externalPictureUrl(deezerId), Modifier.size(160.dp), CircleShape)
                Text(
                    "No está en tu biblioteca", color = OmniColors.Lilac, style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(top = 12.dp),
                )
                Text(
                    artist.name, color = OmniColors.Fog, style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                )
                Text(
                    "${NumberFormat.getIntegerInstance(Locale("es", "ES")).format(artist.fans)} fans en Deezer",
                    color = OmniColors.Haze, style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    if (account?.isAdmin == true) "Dale al play y la canción se descarga a tu biblioteca y empieza a sonar."
                    else "Escucha 30 segundos de cada canción.",
                    color = OmniColors.Haze, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        if (s.tracks.isEmpty()) {
            item(key = "vacio") {
                Text(
                    "Deezer no tiene canciones de este artista.", color = OmniColors.Haze,
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp),
                )
            }
        } else {
            items(s.tracks, key = { it.deezerId }) { t -> ExternalTrackRow(t, t.album) }
        }
        item(key = "pie") {
            Text(
                "Datos y fragmentos de Deezer.", color = OmniColors.Haze, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}
