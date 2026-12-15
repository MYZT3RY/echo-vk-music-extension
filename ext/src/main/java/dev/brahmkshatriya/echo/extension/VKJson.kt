package dev.brahmkshatriya.echo.extension

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/** Одна страница данных VK API. */
data class VKPage(
    val items: List<JsonObject>,
    val total: Long? = null,
    val nextFrom: String? = null
) {
    /**
     * Вычисляет continuation-токен для [dev.brahmkshatriya.echo.common.helpers.PagedData].
     * VK использует числовой offset, поэтому токеном служит количество уже загруженных элементов.
     */
    fun nextOffset(offset: Int, requested: Int): String? {
        if (items.isEmpty()) return null
        val loaded = offset + items.size
        return when {
            total != null -> if (loaded < total) loaded.toString() else null
            nextFrom != null -> nextFrom
            items.size >= requested -> loaded.toString()
            else -> null
        }
    }
}

internal fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull

internal fun JsonObject.long(key: String): Long? =
    (this[key] as? JsonPrimitive)?.longOrNull

internal fun JsonObject.int(key: String): Int? =
    (this[key] as? JsonPrimitive)?.intOrNull

internal fun JsonObject.boolean(key: String): Boolean? {
    val value = (this[key] as? JsonPrimitive)?.contentOrNull ?: return null
    return when (value.lowercase()) {
        "true", "1" -> true
        "false", "0" -> false
        else -> value.toBooleanStrictOrNull()
    }
}

internal fun JsonObject.double(key: String): Double? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()

internal fun JsonObject.objectOrNull(key: String): JsonObject? =
    this[key] as? JsonObject

internal fun JsonObject.arrayOrNull(key: String): JsonArray? =
    this[key] as? JsonArray

/** Возвращает список объектов из массива или из типичных обёрток VK (`items`, `audios`, ...). */
internal fun JsonElement.asJsonObjects(): List<JsonObject> = when (this) {
    is JsonArray -> mapNotNull { it as? JsonObject }
    is JsonObject -> arrayOrNull("items")?.asJsonObjects()
        ?: arrayOrNull("audios")?.asJsonObjects()
        ?: arrayOrNull("playlists")?.asJsonObjects()
        ?: arrayOrNull("albums")?.asJsonObjects()
        ?: emptyList()

    else -> emptyList()
}

/** Преобразует ответ VK в страницу: поддерживает и массив, и объект `{count, items}`. */
internal fun JsonElement.asPage(): VKPage = when (this) {
    is JsonArray -> VKPage(asJsonObjects())
    is JsonObject -> VKPage(
        items = arrayOrNull("items")?.asJsonObjects()
            ?: arrayOrNull("audios")?.asJsonObjects()
            ?: arrayOrNull("playlists")?.asJsonObjects()
            ?: arrayOrNull("albums")?.asJsonObjects()
            ?: emptyList(),
        total = long("count"),
        nextFrom = string("next_from")
    )

    else -> VKPage(emptyList())
}

/**
 * Выбирает максимальное доступное изображение из объектов `thumb`/`photo`
 * (ключи вида `photo_600`) либо из поля `url`.
 */
internal fun JsonObject.preferredImageUrl(): String? {
    val source = objectOrNull("thumb") ?: objectOrNull("photo") ?: objectOrNull("cover") ?: this
    val fromSizes = source.entries.mapNotNull { (key, value) ->
        if (!key.startsWith("photo_")) return@mapNotNull null
        val size = key.removePrefix("photo_").toIntOrNull() ?: return@mapNotNull null
        val url = (value as? JsonPrimitive)?.contentOrNull?.takeIf { it.startsWith("http") }
            ?: return@mapNotNull null
        size to url
    }.maxByOrNull { it.first }?.second
    return fromSizes ?: source.string("url")?.takeIf { it.startsWith("http") }
}
