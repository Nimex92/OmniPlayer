package dev.nimex.omniplayer.api

/** Lo que las pantallas leen del servidor (y los «me gusta»). `OmniApi` lo implementa; las pruebas usan uno falso. */
interface LibraryApi {
    suspend fun mix(): List<Track>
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
    suspend fun myProfile(): MyProfile
    suspend fun userProfile(id: String): UserProfile
    suspend fun updateName(name: String): MyProfile
    suspend fun uploadAvatar(bytes: ByteArray, mimeType: String): MyProfile
    suspend fun removeAvatar(): MyProfile
    suspend fun topArtists(): List<TopArtist>
    suspend fun topTracks(): List<Track>
}
