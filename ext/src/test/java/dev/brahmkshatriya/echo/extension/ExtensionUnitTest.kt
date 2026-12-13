package dev.brahmkshatriya.echo.extension

import dev.brahmkshatriya.echo.common.models.Feed.Companion.loadAll
import dev.brahmkshatriya.echo.common.models.Feed.Companion.pagedDataOfFirst
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.settings.SettingCategory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import kotlin.system.measureTimeMillis

/**
 * Интеграционные тесты расширения.
 *
 * Живые тесты VK требуют токен и пропускаются, если он не задан:
 * `set VK_ACCESS_TOKEN=...` (или `-DVK_ACCESS_TOKEN=...`).
 */
@OptIn(DelicateCoroutinesApi::class)
@ExperimentalCoroutinesApi
class ExtensionUnitTest {
    private val liveToken: String? =
        System.getenv("VK_ACCESS_TOKEN") ?: System.getProperty("VK_ACCESS_TOKEN")
    private val extension = VKMusicExtension()
    private val searchQuery = "Skrillex"
    private val settings = MockedSettings(
        if (liveToken.isNullOrBlank()) emptyMap()
        else mapOf(
            VKAuthKeys.TOKEN to liveToken,
            VKAuthKeys.USER_AGENT to VKConfig.DEFAULT_USER_AGENT
        )
    )

    private fun requireLiveToken() {
        assumeTrue(
            "Set VK_ACCESS_TOKEN environment/system property to run live VK tests",
            !liveToken.isNullOrBlank()
        )
    }

    @Test
    fun testSettingItems() = runBlocking {
        val items = extension.getSettingItems()
        assertTrue(items.isNotEmpty())
        assertTrue(items.any { it is SettingCategory })
    }

    @Test
    fun testEmptySearch() = testIn("Testing Empty Search") {
        requireLiveToken()
        val shelves = extension.loadSearchFeed("").pagedDataOfFirst().loadPage(null).data
        assertTrue(shelves.isEmpty())
    }

    @Test
    fun testSearch() = testIn("Testing Search") {
        requireLiveToken()
        println("Searching : $searchQuery")
        val feed = extension.loadSearchFeed(searchQuery)
        println("Tabs : ${feed.tabs}")
        val shelves = feed.pagedDataOfFirst().loadPage(null).data
        assertTrue(shelves.isNotEmpty())
        shelves.forEach { println(it) }
    }

    @Test
    fun testHomeFeed() = testIn("Testing Home Feed") {
        requireLiveToken()
        val feed = extension.loadHomeFeed()
        val shelves = feed.pagedDataOfFirst().loadPage(null).data
        println("Tabs : ${feed.tabs}")
        shelves.forEach { println(it) }
    }

    @Test
    fun testLibraryFeed() = testIn("Testing Library Feed") {
        requireLiveToken()
        val feed = extension.loadLibraryFeed()
        val shelves = feed.pagedDataOfFirst().loadPage(null).data
        shelves.forEach { println(it) }
    }

    private suspend fun searchTrack(): Track {
        val shelves = extension.loadSearchFeed(searchQuery)
            .pagedDataOfFirst()
            .loadAll()
        return shelves.firstNotNullOfOrNull { shelf ->
            when (shelf) {
                is Shelf.Item -> shelf.media as? Track
                is Shelf.Lists.Tracks -> shelf.list.firstOrNull()
                is Shelf.Lists.Items -> shelf.list.firstOrNull() as? Track
                else -> null
            }
        } ?: error("Track not found, try a different search query")
    }

    @Test
    fun testTrackGet() = testIn("Testing Track Get") {
        requireLiveToken()
        val search = searchTrack()
        measureTimeMillis {
            val track = extension.loadTrack(search, false)
            println(track)
        }.also { println("time : $it") }
    }

    @Test
    fun testTrackStream() = testIn("Testing Track Stream") {
        requireLiveToken()
        val search = searchTrack()
        measureTimeMillis {
            val track = extension.loadTrack(search, false)
            val streamable = track.servers.firstOrNull() ?: error("Track has no streamable")
            val stream = extension.loadStreamableMedia(streamable, false)
            assertTrue(stream is Streamable.Media.Server)
            println(stream)
        }.also { println("time : $it") }
    }

    @Test
    fun testShareTrack() = testIn("Testing Share") {
        val track = Track(id = "123_456", title = "Test")
        val url = extension.onShare(track)
        assertTrue(url.contains("123_456"))
        println(url)
    }

    // Test Setup
    private val mainThreadSurrogate = newSingleThreadContext("UI thread")

    @Before
    fun setUp() {
        Dispatchers.setMain(mainThreadSurrogate)
        extension.setSettings(settings)
        runBlocking {
            extension.onInitialize()
            extension.onExtensionSelected()
            extension.setLoginUser(null)
        }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        mainThreadSurrogate.close()
    }

    private fun testIn(title: String, block: suspend CoroutineScope.() -> Unit) = runBlocking {
        println("\n-- $title --")
        block.invoke(this)
        println("\n")
    }
}
