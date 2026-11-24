package dev.valid7996.narcicgeteway.platform

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

internal actual suspend fun httpPatchJson(
    url: String,
    headers: Map<String, String>,
    body: String,
    connectTimeoutMs: Int,
    readTimeoutMs: Int,
    socksPort: Int?,
): HttpTextResponse = withContext(Dispatchers.IO) {
    if (socksPort != null && JvmRuntime.resolvesThroughProxy) {
        val response = rawHttpViaSocks(
            method = "PATCH",
            url = url,
            headers = headers,
            body = body.encodeToByteArray(),
            socksPort = socksPort,
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs,
        )
        return@withContext HttpTextResponse(response.code, response.body, response.headers)
    }

    val client = HttpClient.newBuilder()
        .connectTimeout(Duration.ofMillis(connectTimeoutMs.toLong()))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

    val builder = HttpRequest.newBuilder()
        .uri(URI.create(url))
        .timeout(Duration.ofMillis(readTimeoutMs.toLong()))
        .method("PATCH", HttpRequest.BodyPublishers.ofString(body))

    headers.forEach { (k, v) -> builder.header(k, v) }

    val response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
    val responseHeaders = response.headers().map().entries
        .mapNotNull { (k, v) ->
            val value = v.firstOrNull() ?: return@mapNotNull null
            k.lowercase() to value
        }
        .toMap()
    HttpTextResponse(response.statusCode(), response.body().orEmpty(), responseHeaders)
}
