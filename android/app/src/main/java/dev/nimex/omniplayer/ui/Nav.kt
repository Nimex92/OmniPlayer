package dev.nimex.omniplayer.ui

import android.net.Uri
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import dev.nimex.omniplayer.ui.album.AlbumScreen
import dev.nimex.omniplayer.ui.artist.ArtistScreen
import dev.nimex.omniplayer.ui.discover.ExternalArtistScreen
import dev.nimex.omniplayer.ui.downloads.DownloadsScreen
import dev.nimex.omniplayer.ui.home.HomeScreen
import dev.nimex.omniplayer.ui.library.LibraryScreen
import dev.nimex.omniplayer.ui.collection.CollectionKind
import dev.nimex.omniplayer.ui.collection.CollectionScreen
import dev.nimex.omniplayer.ui.likes.LikesScreen
import dev.nimex.omniplayer.ui.player.PlayerScreen
import dev.nimex.omniplayer.ui.playlist.PlaylistScreen
import dev.nimex.omniplayer.ui.profile.ProfileScreen
import dev.nimex.omniplayer.ui.profile.UserProfileScreen
import dev.nimex.omniplayer.ui.search.SearchScreen
import dev.nimex.omniplayer.ui.top.TopScreen

object Routes {
    const val HOME = "inicio"
    const val SEARCH = "buscar"
    const val LIBRARY = "biblioteca"
    const val ALBUM = "album/{id}"
    const val ARTIST = "artista/{id}"
    const val PLAYLIST = "lista/{id}"
    const val LIKES = "megusta"
    const val MIX = "mix"
    const val TOP = "mas-escuchado"
    const val DOWNLOADS = "descargas"
    const val PLAYER = "reproductor"
    const val PROFILE = "perfil"
    const val USER = "persona/{id}"
    const val EXTERNAL = "fuera/{id}"

    fun album(id: String) = "album/${Uri.encode(id)}"
    fun artist(id: String) = "artista/${Uri.encode(id)}"
    fun playlist(id: String) = "lista/${Uri.encode(id)}"
    fun user(id: String) = "persona/${Uri.encode(id)}"
    fun external(deezerId: Long) = "fuera/$deezerId"

    /** Pestañas de la barra de abajo. */
    val TABS = listOf(HOME, SEARCH, LIBRARY)
}

/** Va a una pestaña de abajo conservando el estado de cada una. */
fun NavHostController.openTab(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
fun OmniNavHost(
    nav: NavHostController,
    padding: PaddingValues,
    greeting: String,
    onOpenDownloaded: (String) -> Unit,
) {
    val back: () -> Unit = { nav.popBackStack() }
    val openAlbum: (String) -> Unit = { nav.navigate(Routes.album(it)) }
    val openArtist: (String) -> Unit = { nav.navigate(Routes.artist(it)) }
    val account by LocalDeps.current.account.collectAsStateWithLifecycle()
    val openUser: (String) -> Unit = { id ->
        nav.navigate(if (id == account?.id) Routes.PROFILE else Routes.user(id))
    }
    NavHost(nav, startDestination = Routes.HOME, modifier = Modifier.fillMaxSize().padding(padding)) {
        composable(Routes.HOME) {
            HomeScreen(
                greeting = greeting,
                onOpenAlbum = openAlbum,
                onOpenArtist = openArtist,
                onOpenMix = { nav.navigate(Routes.MIX) },
                onOpenTop = { nav.navigate(Routes.TOP) },
                onOpenExternal = { nav.navigate(Routes.external(it)) },
                onOpenDownloaded = onOpenDownloaded,
                onOpenDownloads = { nav.navigate(Routes.DOWNLOADS) },
                onOpenProfile = { nav.navigate(Routes.PROFILE) },
            )
        }
        composable(Routes.SEARCH) { SearchScreen(
                onOpenAlbum = openAlbum,
                onOpenArtist = openArtist,
                onOpenUser = openUser,
                onOpenPlaylist = { nav.navigate(Routes.playlist(it)) },
            ) }
        composable(Routes.LIBRARY) {
            LibraryScreen(
                onOpenLikes = { nav.navigate(Routes.LIKES) },
                onOpenDownloads = { nav.navigate(Routes.DOWNLOADS) },
                onOpenPlaylist = { nav.navigate(Routes.playlist(it)) },
                onOpenArtist = openArtist,
                onOpenAlbum = openAlbum,
            )
        }
        composable(Routes.ALBUM) { AlbumScreen(it.arguments?.getString("id").orEmpty(), back, openArtist) }
        composable(Routes.ARTIST) {
            ArtistScreen(it.arguments?.getString("id").orEmpty(), back, openAlbum)
        }
        composable(Routes.PLAYLIST) { PlaylistScreen(
                it.arguments?.getString("id").orEmpty(), back,
                onOpenUser = { id -> nav.navigate(Routes.user(id)) },
                onOpenAlbum = openAlbum,
                onOpenArtist = openArtist,
            )
        }
        composable(Routes.LIKES) { LikesScreen(back, openAlbum, openArtist) }
        composable(Routes.MIX) {
            CollectionScreen(
                CollectionKind.MIX, null, back,
                onOpenAlbum = openAlbum, onOpenArtist = openArtist,
                onOpenCreated = { id -> nav.navigate(Routes.playlist(id)) },
            )
        }
        composable(Routes.TOP) { TopScreen(back, openAlbum, openArtist) }
        composable(Routes.DOWNLOADS) { DownloadsScreen(onBack = back, onOpenDownloaded = onOpenDownloaded) }
        composable(Routes.PROFILE) {
            ProfileScreen(onBack = back, onOpenAlbum = openAlbum, onOpenArtist = openArtist, onOpenPlaylist = { nav.navigate(Routes.playlist(it)) })
        }
        composable(Routes.USER) {
            UserProfileScreen(
                it.arguments?.getString("id").orEmpty(), back,
                onOpenPlaylist = { id -> nav.navigate(Routes.playlist(id)) },
            )
        }
        composable(Routes.EXTERNAL) {
            val id = it.arguments?.getString("id")?.toLongOrNull()
            if (id != null) ExternalArtistScreen(id, back)
        }
        composable(Routes.PLAYER) { PlayerScreen(onClose = back) }
    }
}
