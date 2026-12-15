package dev.brahmkshatriya.echo.extension.clients

import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.extension.VKApiService
import dev.brahmkshatriya.echo.extension.VKAuthManager
import dev.brahmkshatriya.echo.extension.VKParser

/**
 * Страница исполнителя: карточка артиста, его треки и альбомы.
 *
 * Использует клиентские методы VK `audio.getArtistById`,
 * `audio.getAudiosByArtist` и `audio.getAlbumsByArtist`.
 */
class VKArtistClient(
    private val api: VKApiService,
    private val auth: VKAuthManager
) {
    suspend fun loadArtist(artist: Artist): Artist {
        auth.requireToken()
        val remote = safe { api.getArtistById(artist.id) }
            ?.let(VKParser::toArtist)
            ?: return artist
        return remote.copy(
            cover = remote.cover ?: artist.cover,
            bio = remote.bio ?: artist.bio,
            subtitle = remote.subtitle ?: artist.subtitle,
            extras = artist.extras + remote.extras
        )
    }

    suspend fun loadFeed(artist: Artist): Feed<Shelf> {
        auth.requireToken()
        val tracksPage = safe { api.getAudiosByArtist(artist.id, 0, PAGE_SIZE) }
            ?: safe { api.searchAudio(artist.name, 0, PAGE_SIZE) }
        val tracks = tracksPage?.items?.map(VKParser::toTrack).orEmpty()
        val albums = safe { api.getAlbumsByArtist(artist.id, 0, PAGE_SIZE) }
            ?.items
            ?.map(VKParser::toAlbum)
            .orEmpty()

        val shelves = mutableListOf<Shelf>()
        if (albums.isNotEmpty()) {
            shelves += Shelf.Lists.Items(
                id = "artist_albums_${artist.id}",
                title = "Альбомы",
                list = albums,
                subtitle = albums.size.takeIf { it > 0 }?.let { "$it альбомов" }
            )
        }
        if (tracks.isNotEmpty()) {
            shelves += Shelf.Category(
                id = "artist_tracks_header_${artist.id}",
                title = "Треки"
            )
            shelves += tracks.map { it.toShelf() }
        }
        return shelves.toFeed(
            Feed.Buttons(showSearch = false, showSort = false, showPlayAndShuffle = true)
        )
    }

    private suspend fun <T> safe(block: suspend () -> T): T? = try {
        block()
    } catch (error: ClientException) {
        throw error
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val PAGE_SIZE = 100
    }
}
