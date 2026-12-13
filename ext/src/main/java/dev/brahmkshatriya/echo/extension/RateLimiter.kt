package dev.brahmkshatriya.echo.extension

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Простой троттлинг запросов: не более [limit] запросов за [windowMillis].
 *
 * VK возвращает ошибку 6 (`Too many requests per second`) при превышении
 * лимита примерно в 3 запроса в секунду, поэтому по умолчанию используется
 * именно это значение.
 *
 * [now] и [sleep] вынесены в параметры, чтобы лимитер можно было
 * детерминированно протестировать без реальных задержек.
 */
class RateLimiter(
    private val limit: Int = 3,
    private val windowMillis: Long = 1_000,
    private val now: () -> Long = System::currentTimeMillis,
    private val sleep: suspend (Long) -> Unit = { delay(it) }
) {
    private val mutex = Mutex()
    private val timestamps = ArrayDeque<Long>()

    init {
        require(limit > 0) { "limit must be positive" }
        require(windowMillis > 0) { "windowMillis must be positive" }
    }

    suspend fun acquire() {
        while (true) {
            val waitFor = mutex.withLock {
                val current = now()
                while (timestamps.isNotEmpty() && current - timestamps.first() >= windowMillis) {
                    timestamps.removeFirst()
                }
                if (timestamps.size < limit) {
                    timestamps.addLast(current)
                    0L
                } else {
                    (windowMillis - (current - timestamps.first()) + 5).coerceAtLeast(5)
                }
            }
            if (waitFor == 0L) return
            sleep(waitFor)
        }
    }
}
