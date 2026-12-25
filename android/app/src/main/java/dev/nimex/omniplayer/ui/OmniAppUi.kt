package dev.nimex.omniplayer.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dev.nimex.omniplayer.AppGraph
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.api.User
import dev.nimex.omniplayer.discover.ExternalDownloads
import dev.nimex.omniplayer.discover.ExternalPlay
import dev.nimex.omniplayer.discover.PreviewPlayer
import dev.nimex.omniplayer.session.SessionState
import dev.nimex.omniplayer.ui.components.OmniIcons
import dev.nimex.omniplayer.ui.login.serverLabel
import dev.nimex.omniplayer.ui.player.MiniPlayer
import dev.nimex.omniplayer.ui.theme.OmniColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.LocalTime

/** Raíz de la app con la sesión iniciada: pestañas, minirreproductor, avisos y lo que se hace al abrir. */
@Composable
fun OmniRoot(graph: AppGraph, player: PlayerConnection, user: User) {
    val context = LocalContext.current
    val done by graph.offline.doneIds.collectAsState(emptySet())
    val doneNow = rememberUpdatedState(done)
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    // Al abrir la app con sesión: retomar descargas, leer los «me gusta» y cargar lo que sonaba.
    LaunchedEffect(user.id) {
        if (graph.restoredFor != user.id) {
            graph.restoredFor = user.id
            player.restoreOnOpen()
        }
        // Lo descargado se compara con el servidor al abrir (sin esperar: no retrasa nada de lo demás).
        graph.appScope.launch {
            try {
                graph.downloads.refreshAndEnqueue()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // WorkManager no disponible: lo retoma la sincronización periódica o el siguiente arranque.
            }
        }
        graph.likes.refresh()
    }

    // La cuenta sale de la sesión: si se cambia el nombre o la foto, Inicio y el perfil se enteran.
    val server = remember(graph) { serverLabel(graph.session.server()?.toString().orEmpty()) }
    val account = remember(graph, server) {
        graph.session.state
            .map { (it as? SessionState.LoggedIn)?.user?.let { u -> Account(u.id, u.name, u.email, server, u.avatarVersion, u.role) } }
            .stateIn(
                graph.appScope, SharingStarted.Eagerly,
                Account(user.id, user.name, user.email, server, user.avatarVersion, user.role),
            )
    }

    // Siendo mando (suena otro dispositivo), los botones y lo que se pone a sonar van al que suena. Los mismos
    // mandos para `player` y para `play`: tocar un disco en el móvil cambia lo que suena en el PC.
    val controlsScope = rememberCoroutineScope()
    val controls = remember(graph, player) { RemoteAwareControls(player, graph.devices, controlsScope) }
    val deps = remember(graph, player) {
        val play = playAction(
            controls, graph.messages,
            online = { graph.connectivity.online.value },
            done = { doneNow.value },
            beforeLocalPlay = { askNotificationsOnce(context) { notifications.launch(it) } },
        )
        // Lo de fuera que pone algo a sonar se lanza en appScope (IO): vuelve al hilo principal para el reproductor.
        val playOne: (List<Track>) -> Unit = { tracks ->
            graph.appScope.launch(Dispatchers.Main) { play(tracks, 0, false, true) }
        }
        // El fragmento se maneja en el hilo principal y vive lo que esta raíz.
        val preview = PreviewPlayer(
            audio = graph.previewAudio,
            player = controls,
            previewUrl = { id ->
                try {
                    graph.api.externalPreviewUrl(id).toString()
                } catch (e: IOException) {
                    null
                }
            },
            messages = graph.messages,
            scope = CoroutineScope(controlsScope.coroutineContext + Dispatchers.Main.immediate),
        )
        val externalDownloads = ExternalDownloads(
            api = graph.api,
            player = controls,
            play = playOne,
            messages = graph.messages,
            scope = graph.appScope,
            onLibraryChanged = { graph.libraryChanged.tryEmit(Unit) },
        )
        val externalPlay = ExternalPlay(
            preview = preview,
            downloads = externalDownloads,
            api = graph.api,
            play = playOne,
            isAdmin = { account.value?.isAdmin == true },
            messages = graph.messages,
            scope = graph.appScope,
        )
        UiDeps(
            api = graph.api,
            connectivity = graph.connectivity,
            offline = graph.offline,
            downloads = graph.downloads,
            likes = graph.likes,
            playlists = graph.playlists,
            messages = graph.messages,
            player = controls,
            coverUrl = { id ->
                try {
                    graph.api.coverUrl(id).toString()
                } catch (e: IOException) {
                    null
                }
            },
            externalPictureUrl = { id ->
                try {
                    graph.api.externalPictureUrl(id).toString()
                } catch (e: IOException) {
                    null
                }
            },
            externalCoverUrl = { id ->
                try {
                    graph.api.externalCoverUrl(id).toString()
                } catch (e: IOException) {
                    null
                }
            },
            play = play,
            likeToggle = { id, liked -> graph.appScope.launch { graph.likes.set(id, liked) } },
            radio = { t ->
                graph.appScope.launch {
                    startRadio(t, graph.api, graph.messages, Dispatchers.Main) { tracks -> play(tracks, 0, false, true) }
                }
            },
            appScope = graph.appScope,
            logout = { graph.appScope.launch { graph.session.logout() } },
            account = account,
            avatarUrl = { id, version ->
                try {
                    graph.api.avatarUrl(id, version).toString()
                } catch (e: IOException) {
                    null
                }
            },
            onProfileChanged = { p ->
                graph.appScope.launch {
                    val current = (graph.session.state.value as? SessionState.LoggedIn)?.user ?: return@launch
                    graph.session.updateUser(current.copy(name = p.name, avatarVersion = p.avatarVersion))
                }
            },
            devices = graph.devices,
            preview = preview,
            externalDownloads = externalDownloads,
            externalPlay = externalPlay,
            libraryChanged = graph.libraryChanged,
        )
    }
    // Al cerrar sesión (o cerrar la actividad) no sigue sonando el fragmento.
    DisposableEffect(graph) { onDispose { graph.previewAudio.stop() } }

    OmniShell(deps, user.name)
}

/**
 * Pestañas, minirreproductor y avisos, solo con [deps] (las pruebas lo pintan con dependencias falsas).
 */
@Composable
fun OmniShell(deps: UiDeps, userName: String? = null) {
    val scope = rememberCoroutineScope()
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(deps) {
        deps.messages.flow.collect {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(it)
        }
    }

    val openDownloaded: (String) -> Unit = { key ->
        when {
            key == "likes" -> nav.navigate(Routes.LIKES)
            key.startsWith("album:") -> nav.navigate(Routes.album(key.removePrefix("album:")))
            key.startsWith("playlist:") -> nav.navigate(Routes.playlist(key.removePrefix("playlist:")))
            else -> scope.launch {
                val tracks = deps.offline.tracksOf(key)
                if (tracks.isEmpty()) {
                    deps.messages.show("Esta canción aún no se ha descargado.")
                } else {
                    deps.play(tracks, 0, false, false)
                }
            }
        }
    }

    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val inPlayer = route == Routes.PLAYER

    androidx.compose.runtime.CompositionLocalProvider(LocalDeps provides deps) {
        Scaffold(
            containerColor = OmniColors.Ink,
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (!inPlayer) {
                    Column {
                        MiniPlayer(onOpen = { nav.navigate(Routes.PLAYER) { launchSingleTop = true } })
                        NavigationBar(containerColor = OmniColors.Plum) {
                            TabItem(route, Routes.HOME, "Inicio", OmniIcons.Home) { nav.openTab(Routes.HOME) }
                            TabItem(route, Routes.SEARCH, "Buscar", OmniIcons.Search) { nav.openTab(Routes.SEARCH) }
                            TabItem(route, Routes.LIBRARY, "Biblioteca", OmniIcons.Library) {
                                nav.openTab(Routes.LIBRARY)
                            }
                        }
                    }
                }
            },
        ) { padding ->
            OmniNavHost(nav, padding, greeting(LocalTime.now().hour, userName), openDownloaded)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.TabItem(
    current: String?,
    route: String,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    NavigationBarItem(
        selected = current == route,
        onClick = onClick,
        icon = { Icon(icon, contentDescription = null) },
        label = { Text(label) },
        colors = NavigationBarItemDefaults.colors(
            selectedIconColor = OmniColors.Fog,
            selectedTextColor = OmniColors.Fog,
            indicatorColor = OmniColors.Violet,
            unselectedIconColor = OmniColors.Haze,
            unselectedTextColor = OmniColors.Haze,
        ),
    )
}

/**
 * La primera vez que se pone algo a sonar (Android 13 o más), pide permiso para la notificación del reproductor.
 * Solo se pregunta una vez; si se niega, la música suena igual.
 */
private fun askNotificationsOnce(context: Context, launch: (String) -> Unit) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    ) {
        return
    }
    val prefs = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
    if (prefs.getBoolean(KEY_NOTIFICATIONS_ASKED, false)) return
    prefs.edit().putBoolean(KEY_NOTIFICATIONS_ASKED, true).apply()
    launch(Manifest.permission.POST_NOTIFICATIONS)
}

private const val KEY_NOTIFICATIONS_ASKED = "notifications_asked"
