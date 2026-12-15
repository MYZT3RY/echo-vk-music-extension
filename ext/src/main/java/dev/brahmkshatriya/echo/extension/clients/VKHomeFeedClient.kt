package dev.brahmkshatriya.echo.extension.clients

import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.extension.VKApiService
import dev.brahmkshatriya.echo.extension.VKAuthManager
import dev.brahmkshatriya.echo.extension.VKParser

/**
 * Главная страница: «Моя музыка», «Популярное» и «Рекомендации».
 */
class VKHomeFeedClient(
    private val api: VKApiService,
    private val auth: VKAuthManager
) {
    suspend fun loadHomeFeed(): Feed<Shelf> {
        auth.requireToken()
        val shelves = mutableListOf<Shelf>()

        val myMusic = safe { api.getMyAudio(0, HOME_LIMIT) }
        val myTracks = myMusic?.items?.map(VKParser::toTrack).orEmpty()
        if (myTracks.isNotEmpty()) {
            shelves += Shelf.Lists.Tracks(
                id = "home_my_music",
                title = "Моя музыка",
                list = myTracks,
                subtitle = "Первые ${myTracks.size} треков из вашей медиатеки",
                type = Shelf.Lists.Type.Grid
            )
        }

        val popular = safe { api.getPopular(0, HOME_LIMIT) }
        val popularTracks = popular?.items?.map(VKParser::toTrack).orEmpty()
        if (popularTracks.isNotEmpty()) {
            shelves += Shelf.Lists.Tracks(
                id = "home_popular",
                title = "Популярное",
                list = popularTracks,
                type = Shelf.Lists.Type.Grid
            )
        }

        val recommendations = safe { api.getRecommendations(0, HOME_LIMIT) }
        val recommendedTracks = recommendations?.items?.map(VKParser::toTrack).orEmpty()
        if (recommendedTracks.isNotEmpty()) {
            shelves += Shelf.Lists.Tracks(
                id = "home_recommendations",
                title = "Рекомендации",
                list = recommendedTracks,
                type = Shelf.Lists.Type.Grid
            )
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
        private const val HOME_LIMIT = 30
    }
}
