package dev.nimex.omniplayer.ui.album

import androidx.compose.runtime.Composable
import dev.nimex.omniplayer.ui.collection.CollectionKind
import dev.nimex.omniplayer.ui.collection.CollectionScreen

@Composable
fun AlbumScreen(id: String, onBack: () -> Unit, onOpenArtist: (String) -> Unit) =
    CollectionScreen(CollectionKind.ALBUM, id, onBack, onOpenArtist = onOpenArtist)
