package dev.brahmkshatriya.echo.extension.clients

import dev.brahmkshatriya.echo.common.helpers.Page
import dev.brahmkshatriya.echo.common.helpers.PagedData
import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.extension.VKApiException
import dev.brahmkshatriya.echo.extension.VKApiService
import dev.brahmkshatriya.echo.extension.VKParser

/**
 * Загрузка плейлистов, альбомов и текстов песен.
 */
class VKMediaClient(private val api: VKApiService) {

    fun loadPlaylist(playlist: Playlist): Playlist = playlist

    fun loadTracks(playlist: Playlist): Feed<Track> {
        val ownerId = playlist.extras["owner_id"] ?: playlist.id.substringBefore('_')
        val albumId = playlist.extras["playlist_id"] ?: playlist.id.substringAfterLast('_')
        val accessKey = playlist.extras["access_key"]
        return tracksFeed(ownerId, albumId, accessKey)
    }

    fun loadFeed(playlist: Playlist): Feed<Shelf>? = null

    fun loadAlbum(album: Album): Album = album

    fun loadTracks(album: Album): Feed<Track>? {
        val ownerId = album.extras["owner_id"] ?: album.id.substringBefore('_')
        val albumId = album.extras["album_id"] ?: album.id.substringAfterLast('_')
        return tracksFeed(ownerId, albumId, album.extras["access_key"])
    }

    fun loadFeed(album: Album): Feed<Shelf>? = null

    fun searchTrackLyrics(track: Track): Feed<Lyrics> {
        val lyricsId = track.extras["lyrics_id"]?.takeIf { it.isNotBlank() }
        val ownerId = track.extras["owner_id"]?.takeIf { it.isNotBlank() }
        val audioId = track.extras["audio_id"]?.takeIf { it.isNotBlank() }
        val hasLyrics = when (track.extras["has_lyrics"]?.lowercase()) {
            "true" -> true
            "false" -> false
            else -> null
        }
        val canAttempt = hasLyrics == true || lyricsId != null ||
            (hasLyrics == null && ownerId != null && audioId != null)
        if (!canAttempt) return emptyList<Lyrics>().toFeed(Feed.Buttons.EMPTY)
        return listOf(VKParser.toLyrics(track, lyricsId))
            .toFeed(Feed.Buttons.EMPTY)
    }

    suspend fun loadLyrics(lyrics: Lyrics): Lyrics {
        val legacyId = lyrics.extras["lyrics_id"]?.takeIf { it.isNotBlank() }
            ?: lyrics.id.takeIf { it.isNotBlank() && it.toLongOrNull() != null }
        val response = api.getLyrics(
            lyricsId = legacyId,
            ownerId = lyrics.extras["owner_id"],
            audioId = lyrics.extras["audio_id"],
            accessKey = lyrics.extras["access_key"]
        )
        val parsed = VKParser.parseLyricsResponse(response)
            ?: throw VKApiException(-3, "Текст песни недоступен или удалён.")
        return lyrics.copy(lyrics = parsed)
    }

    private fun tracksFeed(ownerId: String, albumId: String, accessKey: String?): Feed<Track> =
        PagedData.Continuous { continuation ->
            val offset = continuation?.toIntOrNull() ?: 0
            val page = api.getPlaylistTracks(ownerId, albumId, accessKey, offset, PAGE_SIZE)
            Page(
                page.items.map(VKParser::toTrack),
                page.nextOffset(offset, PAGE_SIZE)
            )
        }.toFeed(Feed.Buttons(showSearch = false, showSort = false, showPlayAndShuffle = true))

    companion object {
        private const val PAGE_SIZE = 100
    }
}
