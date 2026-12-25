package dev.nimex.omniplayer.ui

import dev.nimex.omniplayer.api.Album
import dev.nimex.omniplayer.api.Artist
import dev.nimex.omniplayer.api.BecauseYouListen
import dev.nimex.omniplayer.api.DiscoverArtist
import dev.nimex.omniplayer.api.DownloadJob
import dev.nimex.omniplayer.api.ExternalArtist
import dev.nimex.omniplayer.api.ExternalTrack
import dev.nimex.omniplayer.api.Mix
import dev.nimex.omniplayer.api.LibraryApi
import dev.nimex.omniplayer.api.MyProfile
import dev.nimex.omniplayer.api.Playlist
import dev.nimex.omniplayer.api.PlaylistDetail
import dev.nimex.omniplayer.api.Recommendations
import dev.nimex.omniplayer.api.SearchResult
import dev.nimex.omniplayer.api.TopArtist
import dev.nimex.omniplayer.api.UserProfile
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.data.DownloadSummary
import dev.nimex.omniplayer.data.DownloadedCollection
import dev.nimex.omniplayer.data.OfflineLibrary
import dev.nimex.omniplayer.data.PendingLikeDao
import dev.nimex.omniplayer.data.PendingLikeEntity
import dev.nimex.omniplayer.devices.Command
import dev.nimex.omniplayer.devices.DevicesState
import dev.nimex.omniplayer.devices.RemoteLink
import dev.nimex.omniplayer.downloads.DownloadControls
import androidx.media3.common.Player
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(val dispatcher: TestDispatcher = UnconfinedTestDispatcher()) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)
    override fun finished(description: Description) = Dispatchers.resetMain()
}

fun track(id: String, album: String = "Disco", albumId: String = "al1") = Track(
    id = id, title = "Canción $id", artist = "Artista", album = album, albumId = albumId, artistId = "ar1",
    trackNo = 1, discNo = 1, durationMs = 180_000, hasCover = true,
)

/** `track(id)` a secas dentro de `FakeLibraryApi` sería su propio `track` (suspend). */
fun trackOf(id: String): Track = track(id)

fun sampleAlbum(id: String) = Album(id, "Álbum $id", "Artista", "ar1", 2020, 3, 540_000, "t1")

/** Servidor falso en memoria: apunta cada llamada; con [failing] todo falla como sin red. */
class FakeLibraryApi : LibraryApi {
    val calls = mutableListOf<String>()
    var failing = false
    var mixTracks = listOf(trackOf("t1"), trackOf("t2"))
    var mixGeneratedFor = "2026-12-25"
    var discoverArtists = listOf(DiscoverArtist(42, "Artista externo", listOf("Artista")))
    var externalArtist = ExternalArtist(42, "Artista externo", 1000)
    var externalTracks = listOf(ExternalTrack(7, "Canción externa", "Artista externo", "Disco externo", 180_000))
    var externalSearchResult = listOf(ExternalTrack(7, "Canción externa", "Artista externo", "Disco externo", 180_000))

    /** Lo que devuelve `downloadJob`, uno por llamada y en orden (el último se repite). */
    val jobs = ArrayDeque<DownloadJob>()
    var albumTracks = listOf(trackOf("t1"), trackOf("t2"), trackOf("t3"))
    var searchResult = SearchResult(tracks = listOf(trackOf("s1")))
    var playlistDetail: PlaylistDetail? = null
    var savedLists: List<Playlist> = emptyList()
    var myLists: List<Playlist> = emptyList()
    var radioTracks = listOf(trackOf("r1"), trackOf("r2"))

    /** Llamadas (por su nombre, sin los argumentos) que fallan aunque el resto funcione. */
    val failingOn = mutableSetOf<String>()

    /** Si no es null, toda llamada lanza esto (p. ej. un `ApiException` del servidor). */
    var failure: Exception? = null

    private fun hit(name: String) {
        calls += name
        failure?.let { throw it }
        if (failing || name.substringBefore(':') in failingOn) throw IOException("Sin red")
    }

    override suspend fun mix(): Mix { hit("mix"); return Mix(mixTracks, mixGeneratedFor) }
    override suspend fun recentAlbums(): List<Album> { hit("recentAlbums"); return listOf(sampleAlbum("al1")) }
    override suspend fun recommendations(): Recommendations {
        hit("recommendations")
        val a = Artist("ar1", "Artista", 1, 3, "t1")
        return Recommendations(listOf(BecauseYouListen(a, listOf(a))), listOf(sampleAlbum("al2")))
    }
    override suspend fun likedTracks(): List<Track> { hit("likedTracks"); return listOf(trackOf("t1")) }
    override suspend fun likedIds(): Set<String> { hit("likedIds"); return emptySet() }
    /** Si no es null, `like` espera a que se complete (para probar lo que pasa mientras tanto). */
    var likeGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    override suspend fun like(trackId: String) {
        likeGate?.await()
        hit("like:$trackId")
    }
    override suspend fun unlike(trackId: String) = hit("unlike:$trackId")
    override suspend fun playlists(): List<Playlist> { hit("playlists"); return myLists }
    override suspend fun playlist(id: String): PlaylistDetail {
        hit("playlist:$id")
        val d = playlistDetail ?: throw IOException("no")
        playlistGate?.await()
        return d
    }
    /** Si no es null, `playlist` lee el estado y espera a que se complete antes de responder. */
    var playlistGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    override suspend fun albums(offset: Int, limit: Int, sort: String): List<Album> {
        hit("albums"); return listOf(sampleAlbum("al1"))
    }
    override suspend fun album(id: String): Pair<Album, List<Track>> { hit("album:$id"); return sampleAlbum(id) to albumTracks }
    override suspend fun artists(): List<Artist> { hit("artists"); return emptyList() }
    override suspend fun artist(id: String): Pair<Artist, List<Album>> {
        hit("artist:$id"); return Artist(id, "Artista", 1, 3) to listOf(sampleAlbum("al1"))
    }
    override suspend fun artistTop(id: String): List<Track> { hit("artistTop:$id"); return emptyList() }
    override suspend fun search(q: String): SearchResult { hit("search:$q"); return searchResult }
    override suspend fun savedPlaylists(): List<Playlist> { hit("savedPlaylists"); return savedLists }
    override suspend fun setPlaylistPublic(id: String, isPublic: Boolean): Playlist {
        hit("setPlaylistPublic:$id:$isPublic")
        return Playlist(id, "Lista", 0, 0, emptyList(), 1, 1, isPublic = isPublic)
    }
    override suspend fun createPlaylist(name: String): Playlist {
        hit("createPlaylist:$name")
        return Playlist("new1", name, 0, 0, emptyList(), 1, 1)
    }
    override suspend fun renamePlaylist(id: String, name: String): Playlist {
        hit("renamePlaylist:$id:$name")
        return Playlist(id, name, 0, 0, emptyList(), 1, 1)
    }
    override suspend fun deletePlaylist(id: String) = hit("deletePlaylist:$id")
    private fun edited(entries: List<dev.nimex.omniplayer.api.PlaylistEntry>): PlaylistDetail {
        val d = playlistDetail ?: throw IOException("no")
        val out = d.copy(entries = entries, trackCount = entries.size)
        playlistDetail = out
        return out
    }
    override suspend fun addToPlaylist(id: String, trackIds: List<String>): PlaylistDetail {
        hit("addToPlaylist:$id:${trackIds.joinToString(",")}")
        val d = playlistDetail ?: throw IOException("no")
        val next = (d.entries.maxOfOrNull { it.id } ?: 0L) + 1
        return edited(d.entries + trackIds.mapIndexed { i, t ->
            dev.nimex.omniplayer.api.PlaylistEntry(next + i, trackOf(t), 1)
        })
    }
    override suspend fun removeFromPlaylist(id: String, entryId: Long): PlaylistDetail {
        hit("removeFromPlaylist:$id:$entryId")
        val d = playlistDetail ?: throw IOException("no")
        return edited(d.entries.filter { it.id != entryId })
    }
    /** Una compuerta por llamada a `reorderPlaylist`, en orden: la llamada aplica el cambio y espera la suya antes de responder. */
    val reorderGates = ArrayDeque<kotlinx.coroutines.CompletableDeferred<Unit>>()
    override suspend fun reorderPlaylist(id: String, entryIds: List<Long>): PlaylistDetail {
        hit("reorderPlaylist:$id:${entryIds.joinToString(",")}")
        val d = playlistDetail ?: throw IOException("no")
        val byId = d.entries.associateBy { it.id }
        val out = edited(entryIds.mapNotNull { byId[it] })
        reorderGates.removeFirstOrNull()?.await()
        return out
    }
    override suspend fun radio(trackId: String): List<Track> { hit("radio:$trackId"); return radioTracks }
    override suspend fun savePlaylist(id: String) = hit("savePlaylist:$id")
    override suspend fun unsavePlaylist(id: String) = hit("unsavePlaylist:$id")
    override suspend fun myProfile(): MyProfile { hit("myProfile"); return MyProfile("u1", "Ana", "ana@x.org", null, 0, 0) }
    override suspend fun userProfile(id: String): UserProfile { hit("userProfile:$id"); return UserProfile(id, "Ana", null, 0) }
    override suspend fun updateName(name: String): MyProfile {
        hit("updateName:$name"); return MyProfile("u1", name, "ana@x.org", null, 0, 0)
    }
    override suspend fun uploadAvatar(bytes: ByteArray, mimeType: String): MyProfile {
        hit("uploadAvatar:$mimeType"); return MyProfile("u1", "Ana", "ana@x.org", 1, 0, 0)
    }
    override suspend fun removeAvatar(): MyProfile { hit("removeAvatar"); return MyProfile("u1", "Ana", "ana@x.org", null, 0, 0) }
    /** Lo que devuelven `topArtists` y `topTracks`, y con qué `range:limit` se pidieron (para comprobar los argumentos). */
    var topArtistList = emptyList<TopArtist>()
    var topTrackList = emptyList<Track>()
    val topArtistCalls = mutableListOf<String>()
    val topTrackCalls = mutableListOf<String>()
    override suspend fun topArtists(range: String, limit: Int?): List<TopArtist> {
        topArtistCalls += "$range:$limit"; hit("topArtists"); return topArtistList
    }
    override suspend fun topTracks(range: String, limit: Int?): List<Track> {
        topTrackCalls += "$range:$limit"; hit("topTracks"); return topTrackList
    }
    override suspend fun track(id: String): Track { hit("track:$id"); return trackOf(id) }
    override suspend fun discover(): List<DiscoverArtist> { hit("discover"); return discoverArtists }
    override suspend fun externalArtist(deezerId: Long): Pair<ExternalArtist, List<ExternalTrack>> {
        hit("externalArtist:$deezerId"); return externalArtist to externalTracks
    }
    override suspend fun externalSearch(q: String): List<ExternalTrack> { hit("externalSearch:$q"); return externalSearchResult }
    override suspend fun startDownload(deezerTrackId: Long): DownloadJob {
        hit("startDownload:$deezerTrackId")
        return DownloadJob("j1", deezerTrackId, "Canción externa", "Artista externo", "queued")
    }
    /** Errores que lanza `downloadJob` antes de contestar, uno por llamada y en orden. */
    val downloadJobErrors = ArrayDeque<Exception>()
    override suspend fun downloadJob(id: String): DownloadJob {
        hit("downloadJob:$id")
        downloadJobErrors.removeFirstOrNull()?.let { throw it }
        return (if (jobs.size > 1) jobs.removeFirst() else jobs.firstOrNull())
            ?: DownloadJob(id, 7, "Canción externa", "Artista externo", "done", 1.0, trackId = "t1")
    }
}

class FakeOffline : OfflineLibrary {
    val collectionsFlow = MutableStateFlow<List<DownloadedCollection>>(emptyList())
    val tracksFlow = MutableStateFlow<List<Track>>(emptyList())
    val searches = mutableListOf<String>()
    override val collections: Flow<List<DownloadedCollection>> = collectionsFlow
    override val downloadedTracks: Flow<List<Track>> = tracksFlow
    override val doneIds: Flow<Set<String>> = tracksFlow.map { l -> l.map { it.id }.toSet() }
    val failedFlow = MutableStateFlow<List<Track>>(emptyList())
    override val failedTracks: Flow<List<Track>> = failedFlow
    override suspend fun search(q: String): List<Track> {
        searches += q
        return tracksFlow.value.filter { q.isNotBlank() && it.title.contains(q, ignoreCase = true) }
    }
    override suspend fun tracksOf(key: String): List<Track> = tracksFlow.value
    override suspend fun idsOf(key: String): List<String> = tracksFlow.value.map { it.id }
}

class FakeDownloads : DownloadControls {
    val marked = MutableStateFlow<Set<String>>(emptySet())
    val marks = mutableListOf<Triple<String, String, String?>>()
    val owners = mutableMapOf<String, String?>()
    val unmarks = mutableListOf<String>()
    val perKey = mutableMapOf<String, MutableStateFlow<DownloadSummary>>()
    var failing = false

    fun progressFlow(key: String) = perKey.getOrPut(key) { MutableStateFlow(DownloadSummary(0, 0, 0, 0)) }

    override fun isMarked(key: String): Flow<Boolean> = marked.map { key in it }
    override fun progressOf(key: String): Flow<DownloadSummary> = progressFlow(key)
    val summary = MutableStateFlow(DownloadSummary(0, 0, 0, 0))
    override val progress: Flow<DownloadSummary> = summary
    override val useMobileData: Flow<Boolean> = MutableStateFlow(false)
    override suspend fun mark(key: String, title: String, coverTrackId: String?, ownerName: String?) {
        if (failing) throw IOException("Sin red")
        marks += Triple(key, title, coverTrackId)
        owners[key] = ownerName
        marked.value = marked.value + key
    }
    var failingUnmark = false
    override suspend fun unmark(key: String) { if (failingUnmark) throw IOException("Sin red"); unmarks += key; marked.value = marked.value - key }
    override suspend fun removeAll() { marked.value = emptySet() }
    val refreshes = mutableListOf<String>()
    override suspend fun refreshIfMarked(key: String) { refreshes += key }
    override suspend fun setUseMobileData(value: Boolean) = Unit
    override suspend fun retry() = Unit
}

class FakePendingLikeDao : PendingLikeDao {
    val rows = linkedMapOf<String, Boolean>()
    override suspend fun upsert(like: PendingLikeEntity) { rows[like.trackId] = like.liked }
    override suspend fun all(): List<PendingLikeEntity> = rows.map { PendingLikeEntity(it.key, it.value) }
    override suspend fun deleteIfUnchanged(trackId: String, liked: Boolean) {
        if (rows[trackId] == liked) rows.remove(trackId)
    }
}

/** Reproductor falso: apunta la cola y la «pone a sonar». */
class FakePlayer : PlayerControls {
    val state = MutableStateFlow(NowPlaying())
    var played: Pair<List<Track>, Int>? = null
    override val nowPlaying: StateFlow<NowPlaying> = state
    override fun positionMs() = 71_000L
    override fun playQueue(tracks: List<Track>, start: Int, shuffle: Boolean) {
        played = tracks to start
        val t = tracks[start]
        state.value = NowPlaying(t, isPlaying = true, durationMs = t.durationMs ?: 0, shuffle = shuffle,
            repeatMode = Player.REPEAT_MODE_ALL, hasNext = true, hasPrevious = false)
    }
    override fun togglePlay() { state.value = state.value.copy(isPlaying = !state.value.isPlaying) }
    override fun next() = Unit
    override fun previous() = Unit
    override fun seekTo(ms: Long) = Unit
    override fun toggleShuffle() = Unit
    override fun cycleRepeat() = Unit
}

/** Mandos locales falsos: apuntan cada llamada (por su nombre). */
class FakePlayerControls : PlayerControls {
    val calls = mutableListOf<String>()
    val state = MutableStateFlow(NowPlaying())
    override val nowPlaying: StateFlow<NowPlaying> = state
    override fun positionMs(): Long = 1_000L
    override fun playQueue(tracks: List<Track>, start: Int, shuffle: Boolean) {
        calls += "playQueue:${tracks.joinToString(",") { it.id }}:$start:$shuffle"
    }
    override fun togglePlay() { calls += "togglePlay" }
    override fun next() { calls += "next" }
    override fun previous() { calls += "previous" }
    override fun seekTo(ms: Long) { calls += "seekTo:$ms" }
    override fun toggleShuffle() { calls += "toggleShuffle" }
    override fun cycleRepeat() { calls += "cycleRepeat" }
}

/** Canal de dispositivos falso: el estado se cambia a mano y apunta órdenes, traspasos y nombres. */
class FakeRemoteLink(initial: DevicesState = DevicesState()) : RemoteLink {
    override val state = MutableStateFlow(initial)
    val sent = mutableListOf<Command>()
    val transfers = mutableListOf<String>()
    val renames = mutableListOf<String>()
    override fun send(command: Command) { sent += command }
    override fun transfer(deviceId: String) { transfers += deviceId }
    override suspend fun rename(name: String): Boolean {
        val n = name.trim()
        if (n.length !in 1..60) return false
        renames += n
        return true
    }
}

/** Audio de fragmentos falso: apunta cada llamada; [emit] hace de aviso del reproductor. */
class FakeClipAudio : dev.nimex.omniplayer.discover.ClipAudio {
    val calls = mutableListOf<String>()
    override var onState: (playing: Boolean, failed: Boolean) -> Unit = { _, _ -> }
    override fun play(url: String) { calls += "play:$url" }
    override fun pause() { calls += "pause" }
    override fun resume() { calls += "resume" }
    override fun stop() { calls += "stop" }
    fun emit(playing: Boolean, failed: Boolean = false) = onState(playing, failed)
}
