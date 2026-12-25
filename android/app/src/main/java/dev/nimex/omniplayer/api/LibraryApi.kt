package dev.nimex.omniplayer.api

/** Lo que las pantallas leen del servidor (y los «me gusta»). `OmniApi` lo implementa; las pruebas usan uno falso. */
interface LibraryApi {
    suspend fun mix(): Mix
    suspend fun recentAlbums(): List<Album>
    suspend fun recommendations(): Recommendations
    suspend fun likedTracks(): List<Track>
    suspend fun likedIds(): Set<String>
    suspend fun like(trackId: String)
    suspend fun unlike(trackId: String)
    suspend fun playlists(): List<Playlist>
    suspend fun playlist(id: String): PlaylistDetail
    suspend fun albums(offset: Int, limit: Int, sort: String): List<Album>
    suspend fun album(id: String): Pair<Album, List<Track>>
    suspend fun artists(): List<Artist>
    suspend fun artist(id: String): Pair<Artist, List<Album>>
    suspend fun artistTop(id: String): List<Track>
    suspend fun search(q: String): SearchResult
    suspend fun savedPlaylists(): List<Playlist>
    suspend fun setPlaylistPublic(id: String, isPublic: Boolean): Playlist
    suspend fun savePlaylist(id: String)
    suspend fun unsavePlaylist(id: String)
    suspend fun createPlaylist(name: String): Playlist
    suspend fun renamePlaylist(id: String, name: String): Playlist
    suspend fun deletePlaylist(id: String)
    suspend fun addToPlaylist(id: String, trackIds: List<String>): PlaylistDetail
    suspend fun removeFromPlaylist(id: String, entryId: Long): PlaylistDetail
    suspend fun reorderPlaylist(id: String, entryIds: List<Long>): PlaylistDetail
    suspend fun radio(trackId: String): List<Track>
    suspend fun myProfile(): MyProfile
    suspend fun userProfile(id: String): UserProfile
    suspend fun updateName(name: String): MyProfile
    suspend fun uploadAvatar(bytes: ByteArray, mimeType: String): MyProfile
    suspend fun removeAvatar(): MyProfile
    suspend fun topArtists(range: String = "30d", limit: Int? = 10): List<TopArtist>
    suspend fun topTracks(range: String = "30d", limit: Int? = 10): List<Track>
    suspend fun track(id: String): Track
    suspend fun discover(): List<DiscoverArtist>
    suspend fun externalArtist(deezerId: Long): Pair<ExternalArtist, List<ExternalTrack>>
    suspend fun externalSearch(q: String): List<ExternalTrack>
    suspend fun startDownload(deezerTrackId: Long): DownloadJob
    suspend fun downloadJob(id: String): DownloadJob
}
