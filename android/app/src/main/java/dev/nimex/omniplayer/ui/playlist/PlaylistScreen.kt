package dev.nimex.omniplayer.ui.playlist

import androidx.compose.runtime.Composable
import dev.nimex.omniplayer.ui.collection.CollectionKind
import dev.nimex.omniplayer.ui.collection.CollectionScreen

@Composable
fun PlaylistScreen(
    id: String,
    onBack: () -> Unit,
    onOpenUser: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
) = CollectionScreen(CollectionKind.PLAYLIST, id, onBack, onOpenUser, onOpenAlbum, onOpenArtist)
