package dev.brahmkshatriya.echo.extension

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Фейковый HTTP-сервер на основе OkHttp [Interceptor].
 *
 * Позволяет проверять URL, query-параметры, тело POST-запросов и
 * отдавать заранее подготовленные ответы VK без реальной сети.
 */
class FakeVKServer : Interceptor {

    data class Recorded(
        val url: HttpUrl,
        val method: String,
        val body: String,
        val headers: Map<String, String> = emptyMap()
    ) {
        val query: Map<String, String>
            get() = url.queryParameterNames.associateWith { url.queryParameter(it).orEmpty() }

        fun contains(fragment: String): Boolean =
            url.toString().contains(fragment) || body.contains(fragment)
    }

    val requests = CopyOnWriteArrayList<Recorded>()

    var handler: (Recorded) -> String = { """{"response":{}}""" }
    var statusCode: (Recorded) -> Int = { 200 }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val buffer = Buffer()
        request.body?.writeTo(buffer)
        val recorded = Recorded(
            url = request.url,
            method = request.method,
            body = buffer.readUtf8(),
            headers = request.headers.names().associateWith { request.header(it).orEmpty() }
        )
        requests += recorded
        val payload = handler(recorded)
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(statusCode(recorded))
            .message("OK")
            .body(payload.toResponseBody("application/json".toMediaType()))
            .build()
    }

    fun client(): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(this)
        .build()

    fun lastRequestTo(pathFragment: String): Recorded? =
        requests.lastOrNull { it.url.toString().contains(pathFragment) }
}
