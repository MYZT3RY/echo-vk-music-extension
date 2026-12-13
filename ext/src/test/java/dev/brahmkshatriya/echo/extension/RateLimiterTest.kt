package dev.brahmkshatriya.echo.extension

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RateLimiterTest {

    @Test
    fun testThrottlesFourthRequest() = runBlocking {
        var time = 0L
        val sleeps = mutableListOf<Long>()
        val limiter = RateLimiter(
            limit = 3,
            windowMillis = 1_000,
            now = { time },
            sleep = { millis ->
                sleeps += millis
                time += millis
            }
        )

        repeat(4) { limiter.acquire() }

        assertEquals(1, sleeps.size)
        assertTrue(sleeps.single() >= 1_000)
    }

    @Test
    fun testAllowsBurstWithinLimit() = runBlocking {
        var time = 0L
        val sleeps = mutableListOf<Long>()
        val limiter = RateLimiter(
            limit = 3,
            windowMillis = 1_000,
            now = { time },
            sleep = { sleeps += it }
        )

        repeat(3) { limiter.acquire() }

        assertTrue(sleeps.isEmpty())
        assertEquals(0L, time)
    }
}
