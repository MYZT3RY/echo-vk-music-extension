package dev.brahmkshatriya.echo.extension

import kotlinx.serialization.json.JsonObject

/**
 * Ошибка VK API с сохранением кода и исходного JSON-объекта ошибки.
 */
class VKApiException(
    val code: Int,
    override val message: String,
    val details: JsonObject? = null
) : Exception(message)

/**
 * Ошибка входа в VK, которую Echo показывает пользователю на экране авторизации.
 */
class VKAuthException(
    override val message: String,
    val captchaUrl: String? = null
) : Exception(message)
