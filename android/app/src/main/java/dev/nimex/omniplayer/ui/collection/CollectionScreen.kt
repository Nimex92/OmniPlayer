package dev.nimex.omniplayer.ui.collection

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import dev.nimex.omniplayer.ui.components.ConfirmDialog
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.ui.components.AddToPlaylistSheet
import dev.nimex.omniplayer.ui.components.MenuOption
import dev.nimex.omniplayer.ui.components.NameDialog
import dev.nimex.omniplayer.ui.components.OmniIcons
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.nimex.omniplayer.ui.LocalDeps
import dev.nimex.omniplayer.ui.components.BackBar
import dev.nimex.omniplayer.ui.components.CollectionHeader
import dev.nimex.omniplayer.ui.components.DownloadButton
import dev.nimex.omniplayer.ui.components.ErrorBox
import dev.nimex.omniplayer.ui.components.Loading
import dev.nimex.omniplayer.ui.components.OfflineBanner
import dev.nimex.omniplayer.ui.components.TrackRow
import dev.nimex.omniplayer.ui.components.trackOptions
import dev.nimex.omniplayer.ui.theme.OmniColors

/** Álbum, lista o «Tus me gusta». */
@Composable
fun CollectionScreen(
    kind: CollectionKind,
    id: String?,
    onBack: () -> Unit,
    onOpenUser: (String) -> Unit = {},
    onOpenAlbum: (String) -> Unit = {},
    onOpenArtist: (String) -> Unit = {},
    /** Al guardar el mix como lista: abre la lista nueva. */
    onOpenCreated: (String) -> Unit = {},
) {
    val deps = LocalDeps.current
    val vm: CollectionViewModel = viewModel {
        CollectionViewModel(kind, id, deps.api, deps.connectivity, deps.offline, deps.downloads, deps.likes, deps.messages,
            deps.appScope, myId = deps.account.value?.id, playlists = deps.playlists,
        )
    }
    val s by vm.state.collectAsStateWithLifecycle()
    val liked by vm.liked.collectAsStateWithLifecycle()
    val done by vm.downloadedIds.collectAsStateWithLifecycle()
    val now by deps.player.nowPlaying.collectAsStateWithLifecycle()
    val online by deps.connectivity.online.collectAsStateWithLifecycle()
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    var confirmPublic by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var addingAlbum by rememberSaveable { mutableStateOf(false) }
    val isPlaylist = kind == CollectionKind.PLAYLIST
    val theirs = isPlaylist && !s.mine

    val listState = rememberLazyListState()
    // Los índices de Reorderable son de la LazyColumn (con las cabeceras delante): se pasan a índices de entrada por su clave.
    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        val entries = vm.state.value.entries
        val a = entries.indexOfFirst { it.id == from.key }
        val b = entries.indexOfFirst { it.id == to.key }
        if (a >= 0 && b >= 0) vm.move(a, b)
    }

    // `s.editable` se calcula al cargar: si la conexión cae después, nada que cambie el servidor sigue a la vista.
    val canEdit = s.editable && online
    val haptic = LocalHapticFeedback.current

    val headerOptions: List<MenuOption> = when {
        canEdit -> listOf(
            MenuOption("Cambiar nombre", OmniIcons.Edit) { renaming = true },
            MenuOption("Borrar lista", OmniIcons.Delete, danger = true) { confirmDelete = true },
        )
        kind == CollectionKind.ALBUM && online && !s.offline && !s.cached -> buildList {
            if (s.tracks.isNotEmpty()) add(MenuOption("Añadir a una lista", OmniIcons.PlaylistAdd) { addingAlbum = true })
            s.artistId?.let { a -> add(MenuOption("Ir al artista", OmniIcons.Artist) { onOpenArtist(a) }) }
        }
        kind == CollectionKind.MIX && online && !s.offline && !s.cached && s.tracks.isNotEmpty() -> listOf(
            MenuOption("Guardar como lista", OmniIcons.PlaylistAdd) { vm.saveMixAsList(onOpenCreated) },
        )
        else -> emptyList()
    }

    @Composable
    fun Line(i: Int, t: Track, modifier: Modifier = Modifier, editOptions: List<MenuOption> = emptyList(), handle: (@Composable () -> Unit)? = null) {
        TrackRow(
            track = t,
            liked = t.id in liked,
            downloaded = t.id in done,
            current = now.track?.id == t.id,
            onClick = { deps.play(s.tracks, i, false, true) },
            onLike = { vm.toggleLike(t) },
            options = trackOptions(
                t, online, t.id in done, deps.radio,
                onOpenAlbum = onOpenAlbum.takeIf { kind != CollectionKind.ALBUM },
                onOpenArtist = onOpenArtist,
                onDownload = vm::downloadTrack,
            ) + editOptions,
            addToPlaylist = online,
            number = if (kind == CollectionKind.ALBUM) t.trackNo ?: (i + 1) else null,
            modifier = modifier,
            dragHandle = handle,
        )
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            item(key = "atras") { BackBar(onBack) }
            item(key = "cabecera") {
                CollectionHeader(
                    label = s.label,
                    title = s.title,
                    subtitle = s.subtitle,
                    coverTrackId = s.coverTrackId,
                    onPlay = { deps.play(s.tracks, 0, false, false) }.takeIf { s.tracks.isNotEmpty() },
                    onShuffle = { deps.play(s.tracks, s.tracks.indices.random(), true, false) }
                        .takeIf { s.tracks.isNotEmpty() },
                    byline = s.owner?.takeIf { theirs }?.let { "de ${it.name}" },
                    onByline = { onOpenUser(s.owner!!.id) }.takeIf { theirs && !s.offline && s.owner?.id.orEmpty().isNotEmpty() },
                ) {
                    if (!s.offline || s.download.marked) {
                        DownloadButton(s.download, onClick = {
                            if (s.download.marked) confirmRemove = true else vm.toggleDownload()
                        })
                    }
                    HeaderMenu(
                        when (kind) {
                            CollectionKind.PLAYLIST -> "Más opciones de la lista"
                            CollectionKind.MIX -> "Más opciones del mix"
                            else -> "Más opciones del álbum"
                        },
                        headerOptions,
                    )
                }
            }
            // Sin red no se cambia nada en el servidor: ni interruptor ni «Guardar».
            if (isPlaylist && !s.offline && !s.loading && s.error == null) item(key = "lista") {
                if (s.mine) {
                    PublicSwitch(
                        checked = s.isPublic,
                        onChange = { if (it) confirmPublic = true else vm.setPublic(false) },
                    )
                } else {
                    TextButton(
                        onClick = vm::toggleSaved,
                        modifier = Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp),
                    ) {
                        Text(
                            if (s.saved) "Quitar de tu biblioteca" else "Guardar en tu biblioteca",
                            color = OmniColors.Lilac,
                        )
                    }
                }
            }
            if (s.offline) item(key = "offline") { OfflineBanner() }
            if (s.loading) item(key = "cargando") { Loading() }
            if (kind == CollectionKind.MIX && !s.loading && s.error == null && s.tracks.isEmpty()) item(key = "vacio") {
                Text(
                    "Todavía no hay música para hacer un mix.",
                    color = OmniColors.Haze,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                )
            }
            s.error?.let { item(key = "error") { ErrorBox(it, onRetry = vm::load) } }
            if (s.entries.isNotEmpty()) {
                // Las filas de una lista se identifican por su entrada: una canción puede estar dos veces.
                itemsIndexed(s.entries, key = { _, e -> e.id }) { i, e ->
                    val last = i == s.entries.lastIndex
                    ReorderableItem(reorder, key = e.id, enabled = canEdit) { dragging ->
                        val bg = if (dragging) Modifier.background(OmniColors.Plum2) else Modifier
                        if (!canEdit) {
                            Line(i, e.track, bg)
                        } else {
                            Line(
                                i, e.track,
                                modifier = bg.semantics {
                                    customActions = buildList {
                                        if (i > 0) add(CustomAccessibilityAction("Subir") { vm.moveBy(i, -1); true })
                                        if (!last) add(CustomAccessibilityAction("Bajar") { vm.moveBy(i, 1); true })
                                    }
                                },
                                editOptions = listOf(
                                    MenuOption("Subir", OmniIcons.ArrowUp, enabled = i > 0) { vm.moveBy(i, -1) },
                                    MenuOption("Bajar", OmniIcons.ArrowDown, enabled = !last) { vm.moveBy(i, 1) },
                                    MenuOption("Quitar de esta lista", OmniIcons.Delete, danger = true) { vm.removeEntry(e.id) },
                                ),
                                handle = {
                                    // onDragStopped salta al soltar y al cancelar: siempre se manda el orden.
                                    Box(
                                        Modifier
                                            .size(48.dp)
                                            .draggableHandle(
                                                onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                                                onDragStopped = { vm.commitOrder() },
                                            )
                                            // Mover ya está en las acciones de la fila (Subir/Bajar): el asa no se lee aparte.
                                            .clearAndSetSemantics { testTag = "asa-${e.id}" },
                                        contentAlignment = Alignment.Center,
                                    ) { Icon(OmniIcons.DragHandle, contentDescription = null, tint = OmniColors.Haze) }
                                },
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(s.tracks, key = { i, t -> "$i-${t.id}" }) { i, t -> Line(i, t) }
            }
            item(key = "fin") { Spacer(Modifier.padding(16.dp)) }
        }
    }

    if (renaming) {
        NameDialog("Cambiar nombre", s.title, onSave = vm::rename, onDismiss = { renaming = false })
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = "¿Borrar la lista?",
            text = "Se borrará «${s.title}». Las canciones siguen en tu biblioteca.",
            action = "Borrar",
            onConfirm = { vm.delete(onBack) },
            onDismiss = { confirmDelete = false },
        )
    }

    if (addingAlbum) AddToPlaylistSheet(s.tracks, onDismiss = { addingAlbum = false })

    if (confirmPublic) {
        ConfirmDialog(
            title = "¿Hacer pública esta lista?",
            text = "La verán todas las personas de este servidor.",
            action = "Hacer pública",
            onConfirm = { vm.setPublic(true) },
            onDismiss = { confirmPublic = false },
        )
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("¿Quitar la descarga?") },
            text = { Text("«${s.title}» dejará de estar en el móvil. Las canciones que estén en otras descargas se quedan.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false
                    vm.toggleDownload()
                }) { Text("Quitar", color = OmniColors.Orchid) }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancelar") } },
            containerColor = OmniColors.Plum2,
        )
    }
}

/** «Pública» con su interruptor: toda la fila se pulsa y un lector de pantalla la lee como un interruptor. */
@Composable
private fun PublicSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Pública", color = OmniColors.Fog, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = OmniColors.Fog,
                checkedTrackColor = OmniColors.Violet,
                uncheckedThumbColor = OmniColors.Haze,
                uncheckedTrackColor = OmniColors.Plum2,
            ),
        )
    }
}
