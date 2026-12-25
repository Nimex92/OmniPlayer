package dev.nimex.omniplayer.ui.profile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.nimex.omniplayer.data.DownloadSummary
import dev.nimex.omniplayer.ui.Account
import dev.nimex.omniplayer.ui.LocalDeps
import dev.nimex.omniplayer.ui.components.ArtistCard
import dev.nimex.omniplayer.ui.components.Avatar
import dev.nimex.omniplayer.ui.components.BackBar
import dev.nimex.omniplayer.ui.components.CoverCard
import dev.nimex.omniplayer.ui.components.ErrorBox
import dev.nimex.omniplayer.ui.components.Loading
import dev.nimex.omniplayer.ui.components.LogoutConfirmDialog
import dev.nimex.omniplayer.ui.components.OfflineBanner
import dev.nimex.omniplayer.ui.components.SectionTitle
import dev.nimex.omniplayer.ui.components.TrackRow
import dev.nimex.omniplayer.ui.components.trackOptions
import dev.nimex.omniplayer.ui.collection.downloadSingleTrack
import kotlinx.coroutines.launch
import dev.nimex.omniplayer.ui.theme.OmniColors

/** Tu perfil. Sin red enseña la cuenta guardada y deja cerrar sesión igual. */
@Composable
fun ProfileScreen(
    onBack: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenPlaylist: (String) -> Unit,
) {
    val deps = LocalDeps.current
    val vm: ProfileViewModel = viewModel {
        ProfileViewModel(deps.api, deps.connectivity, deps.messages, deps.onProfileChanged)
    }
    val s by vm.state.collectAsStateWithLifecycle()
    val account by deps.account.collectAsStateWithLifecycle()
    val liked by deps.likes.liked.collectAsStateWithLifecycle()
    val now by deps.player.nowPlaying.collectAsStateWithLifecycle()
    val online by deps.connectivity.online.collectAsStateWithLifecycle()
    val done by deps.offline.doneIds.collectAsStateWithLifecycle(emptySet())
    val summary by deps.downloads.progress.collectAsStateWithLifecycle(DownloadSummary(0, 0, 0, 0))
    var editing by rememberSaveable { mutableStateOf(false) }
    var confirmLogout by rememberSaveable { mutableStateOf(false) }

    val p = s.profile
    val name = p?.name ?: account?.name.orEmpty()
    val id = p?.id ?: account?.id
    val version = if (p != null) p.avatarVersion else account?.avatarVersion
    val photo = if (id != null && version != null) deps.avatarUrl(id, version) else null

    LazyColumn(Modifier.fillMaxSize().testTag("perfil")) {
        item(key = "atras") { BackBar(onBack) }
        item(key = "cabecera") {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Avatar(name, photo, 112.dp)
                Spacer(Modifier.height(14.dp))
                Text("Perfil", color = OmniColors.Lilac, style = MaterialTheme.typography.labelLarge)
                Text(
                    name, color = OmniColors.Fog, style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center, maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (p != null) {
                    Text(
                        profileLine(p.publicPlaylistCount, p.playsThisMonth),
                        color = OmniColors.Haze, style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = { editing = true }) { Text("Editar perfil", color = OmniColors.Fog) }
                }
            }
        }
        if (s.offline) item(key = "offline") { OfflineBanner("Sin conexión: solo se ve tu cuenta") }
        if (s.loading && p == null) item(key = "cargando") { Loading() }
        s.error?.let { item(key = "error") { ErrorBox(it, onRetry = vm::load) } }

        if (!s.offline && p != null) {
            item(key = "t-artistas") { PrivateTitle("Tus artistas más escuchados este mes") }
            if (s.topArtists.isEmpty()) {
                item(key = "sin-artistas") { Empty("Aún no has escuchado nada este mes.") }
            } else {
                item(key = "artistas") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        items(s.topArtists, key = { it.id }) { a ->
                            ArtistCard(a.name, a.coverTrackId, onClick = { onOpenArtist(a.id) })
                        }
                    }
                }
            }
            item(key = "t-canciones") { PrivateTitle("Tus canciones más escuchadas este mes") }
            if (s.topTracks.isEmpty()) {
                item(key = "sin-canciones") { Empty("Aún no has escuchado nada este mes.") }
            } else {
                itemsIndexed(s.topTracks, key = { i, t -> "top-$i-${t.id}" }) { i, t ->
                    TrackRow(
                        track = t,
                        liked = t.id in liked,
                        downloaded = t.id in done,
                        current = now.track?.id == t.id,
                        onClick = { deps.play(s.topTracks, i, false, true) },
                        onLike = { deps.likeToggle(t.id, t.id !in liked) },
                        options = trackOptions(
                            t, online, t.id in done, deps.radio, onOpenAlbum, onOpenArtist,
                            onDownload = { tr -> deps.appScope.launch { downloadSingleTrack(deps.downloads, deps.messages, tr) } },
                        ),
                        addToPlaylist = online,
                    )
                }
            }
            item(key = "t-listas") { SectionTitle("Listas públicas") }
            if (s.publicPlaylists.isEmpty()) {
                item(key = "sin-listas") { Empty("Aún no has hecho pública ninguna lista.") }
            } else {
                item(key = "listas") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        items(s.publicPlaylists, key = { it.id }) { l ->
                            CoverCard(
                                l.name, plural(l.trackCount, "canción", "canciones"), l.coverTrackIds.firstOrNull(),
                                onClick = { onOpenPlaylist(l.id) },
                            )
                        }
                    }
                }
            }
        }

        item(key = "cuenta") {
            Column {
                SectionTitle("Cuenta")
                account?.let { AccountRow(it, photo) }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { confirmLogout = true },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = OmniColors.Plum3, contentColor = OmniColors.Fog),
                ) { Text("Cerrar sesión", fontWeight = FontWeight.SemiBold) }
                Spacer(Modifier.height(32.dp))
            }
        }
    }

    if (editing && p != null) {
        EditProfileDialog(
            name = p.name,
            imageUrl = photo,
            hasPhoto = p.avatarVersion != null,
            saving = s.saving,
            onSave = { if (it != p.name) vm.rename(it) },
            onPickPhoto = vm::uploadAvatar,
            onRemovePhoto = vm::removeAvatar,
            onDismiss = { editing = false },
        )
    }
    if (confirmLogout) {
        LogoutConfirmDialog(
            downloadedBytes = summary.bytes,
            onConfirm = deps.logout,
            onDismiss = { confirmLogout = false },
        )
    }
}

/** Título de una sección que solo ves tú, con su nota. */
@Composable
private fun PrivateTitle(text: String) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 10.dp)) {
        Text(text, color = OmniColors.Fog, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Solo lo ves tú", color = OmniColors.Haze, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Empty(text: String) {
    Text(text, color = OmniColors.Haze, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp))
}

/** La foto (o la inicial), el nombre y, debajo, el correo y el servidor. */
@Composable
private fun AccountRow(account: Account, photo: String?) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(account.name.ifBlank { account.email }, photo, 44.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            if (account.name.isNotBlank()) {
                Text(
                    account.name, color = OmniColors.Fog, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                listOf(account.email, account.server).filter { it.isNotBlank() }.joinToString(" · "),
                color = OmniColors.Haze, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
