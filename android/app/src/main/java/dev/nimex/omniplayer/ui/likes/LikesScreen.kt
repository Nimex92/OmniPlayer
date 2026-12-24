package dev.nimex.omniplayer.ui.likes

import androidx.compose.runtime.Composable
import dev.nimex.omniplayer.ui.collection.CollectionKind
import dev.nimex.omniplayer.ui.collection.CollectionScreen

@Composable
fun LikesScreen(onBack: () -> Unit) = CollectionScreen(CollectionKind.LIKES, null, onBack)
