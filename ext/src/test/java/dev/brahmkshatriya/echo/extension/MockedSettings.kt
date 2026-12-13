package dev.brahmkshatriya.echo.extension

import dev.brahmkshatriya.echo.common.settings.Settings
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory реализация [Settings] для юнит-тестов.
 */
class MockedSettings(initial: Map<String, String?> = emptyMap()) : Settings {
    private val values = ConcurrentHashMap<String, Any?>()

    init {
        initial.forEach { (key, value) ->
            if (value != null) values[key] = value
        }
    }

    override fun getBoolean(key: String): Boolean? = values[key] as? Boolean

    override fun getInt(key: String): Int? = values[key] as? Int

    override fun getString(key: String): String? = values[key] as? String

    override fun getStringSet(key: String): Set<String>? {
        @Suppress("UNCHECKED_CAST")
        return values[key] as? Set<String>
    }

    override fun putBoolean(key: String, value: Boolean?) {
        if (value == null) values.remove(key) else values[key] = value
    }

    override fun putInt(key: String, value: Int?) {
        if (value == null) values.remove(key) else values[key] = value
    }

    override fun putString(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }

    override fun putStringSet(key: String, value: Set<String>?) {
        if (value == null) values.remove(key) else values[key] = value
    }
}
