package dev.brahmkshatriya.echo.extension

import dev.brahmkshatriya.echo.common.models.ImageHolder.NetworkRequestImageHolder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VKParserTest {

    private fun jsonObject(text: String) =
        Json.parseToJsonElement(text).jsonObject

    @Test
    fun testTrackMapping() {
        val track = VKParser.toTrack(
            jsonObject(
                """
                {
                  "id": 456,
                  "owner_id": 123,
                  "artist": "Artist A feat. Artist B",
                  "title": "Song",
                  "duration": 185,
                  "url": "https://cs.vk.com/audio/1/index.m3u8?extra=1",
                  "lyrics_id": 777,
                  "access_key": "audio-key",
                  "is_explicit": true,
                  "album": {
                    "id": 10,
                    "owner_id": 123,
                    "title": "Album",
                    "access_key": "album-key",
                    "thumb": {
                      "photo_68": "https://img/68.jpg",
                      "photo_600": "https://img/600.jpg"
                    }
                  }
                }
                """.trimIndent()
            )
        )

        assertEquals("123_456", track.id)
        assertEquals("Song", track.title)
        assertEquals(185_000L, track.duration!!)
        assertTrue(track.isExplicit)
        assertEquals(listOf("Artist A", "Artist B"), track.artists.map { it.name })
        assertEquals("777", track.extras["lyrics_id"])
        assertEquals("audio-key", track.extras["access_key"])

        val cover = track.cover
        assertTrue(cover is NetworkRequestImageHolder)
        assertEquals("https://img/600.jpg", (cover as NetworkRequestImageHolder).request.url)

        val album = track.album
        assertNotNull(album)
        assertEquals("123_10", album!!.id)
        assertEquals("Album", album.title)
        assertEquals("10", album.extras["album_id"])

        val streamable = track.streamables.single()
        assertEquals("HLS", streamable.title)
        assertEquals(
            "https://cs.vk.com/audio/1/index.m3u8?extra=1",
            streamable.extras["url"]
        )
    }

    @Test
    fun testPlaylistAndAlbumMapping() {
        val playlist = VKParser.toPlaylist(
            jsonObject(
                """
                {
                  "id": 55,
                  "owner_id": 123,
                  "title": "My playlist",
                  "count": 12,
                  "followers": 3,
                  "access_key": "playlist-key",
                  "description": "desc",
                  "photo": {
                    "photo_68": "https://img/68.jpg",
                    "photo_1200": "https://img/1200.jpg"
                  }
                }
                """.trimIndent()
            ),
            currentUserId = "123"
        )
        assertEquals("123_55", playlist.id)
        assertEquals(12L, playlist.trackCount!!)
        assertTrue(playlist.isEditable)
        assertEquals("55", playlist.extras["playlist_id"])
        assertTrue(playlist.subtitle!!.contains("12"))
        assertEquals(
            "https://img/1200.jpg",
            (playlist.cover as NetworkRequestImageHolder).request.url
        )

        val album = VKParser.toAlbum(
            jsonObject(
                """
                {
                  "id": 77,
                  "owner_id": 5,
                  "title": "Album",
                  "count": 8,
                  "year": 2020,
                  "thumb": { "photo_270": "https://img/270.jpg" }
                }
                """.trimIndent()
            )
        )
        assertEquals("5_77", album.id)
        assertEquals(8L, album.trackCount!!)
        assertEquals("77", album.extras["album_id"])
        assertEquals(2020, album.releaseDate!!.year)
    }

    @Test
    fun testHlsDetection() {
        assertTrue("https://cdn/index.m3u8?extra=1".isHlsStream())
        assertTrue("https://cdn/path/index.M3U8".isHlsStream())
        assertFalse("https://cdn/audio.mp3".isHlsStream())
    }

    @Test
    fun testPageContinuation() {
        val item = jsonObject("""{"id": 1, "owner_id": 2}""")
        assertEquals("51", VKPage(listOf(item), total = 101).nextOffset(50, 50))
        assertNull(VKPage(listOf(item), total = 51).nextOffset(50, 50))
        assertEquals("1", VKPage(listOf(item)).nextOffset(0, 1))
        assertNull(VKPage(emptyList(), total = 100).nextOffset(0, 50))
    }
}
