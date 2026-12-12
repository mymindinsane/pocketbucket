package dev.pocketbucket.data

import dev.pocketbucket.auth.Connection
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import io.ktor.utils.io.readRemaining
import kotlinx.io.readByteArray

/** Owns the supplied engine. No cookies, logging, retries or redirects. */
class BitbucketApi(engine: HttpClientEngine, private val connection: Connection) : AutoCloseable {
    private val json = Json { ignoreUnknownKeys = true }
    private val client = HttpClient(engine) {
        expectSuccess = false
        followRedirects = false
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        install(HttpTimeout) {
            requestTimeoutMillis = 30_000
            connectTimeoutMillis = 15_000
            socketTimeoutMillis = 30_000
        }
    }

    internal suspend inline fun <reified T> get(
        segments: List<String>, start: Int? = null, limit: Int = 25, state: String? = null,
    ): T {
        require(start == null || start >= 0)
        require(limit in 1..100)
        return request(segments, query = buildMap {
            if (start != null) { put("start", start.toString()); put("limit", limit.toString()) }
            state?.let { put("state", it) }
        })
    }

    internal suspend inline fun <reified T> request(
        segments: List<String>, method: HttpMethod = HttpMethod.Get,
        query: Map<String, String> = emptyMap(), body: JsonElement? = null,
    ): T = safeRequest {
        client.prepareRequest {
                this.method = method
                url {
                    takeFrom(connection.server.value)
                    appendPathSegments("rest", "api", "1.0")
                    segments.forEach { appendPathSegments(it, encodeSlash = true) }
                    query.forEach { (key, value) -> parameters.append(key, value) }
                }
                header(HttpHeaders.Authorization, connection.credentials.authorizationHeader())
                header(HttpHeaders.Accept, ContentType.Application.Json.toString())
                header(HttpHeaders.CacheControl, "no-store")
                if (body != null) { contentType(ContentType.Application.Json); setBody(body.toString()) }
            }.execute { response ->
                checkStatus(response)
                json.decodeFromString<T>(readLimited(response, 4_000_000))
            }
    }

    // Atlassian's authenticated identity endpoint works for both Basic and personal tokens.
    internal suspend fun authenticatedUsername(): String = safeRequest {
        client.prepareGet {
            url {
                takeFrom(connection.server.value)
                appendPathSegments("plugins", "servlet", "applinks", "whoami")
            }
            header(HttpHeaders.Authorization, connection.credentials.authorizationHeader())
            header(HttpHeaders.Accept, "text/plain")
            header(HttpHeaders.CacheControl, "no-store")
        }.execute { response ->
            checkStatus(response)
            readLimited(response, 512).trim().also {
                if (it.isBlank() || it == "anonymous" || it.any { char -> char == '<' || char.isISOControl() })
                    throw ApiFailure.InvalidResponse()
            }
        }
    }

    @PublishedApi
    internal suspend fun readLimited(response: HttpResponse, limit: Long): String {
        val bytes = response.bodyAsChannel().readRemaining(limit + 1).readByteArray()
        if (bytes.size > limit) throw ApiFailure.TooLarge()
        return bytes.decodeToString(throwOnInvalidSequence = true)
    }

    private fun checkStatus(response: HttpResponse) {
            when (response.status.value) {
                in 200..299 -> Unit
                400 -> throw ApiFailure.Rejected()
                401 -> throw ApiFailure.Unauthorized()
                403 -> throw ApiFailure.Forbidden()
                404 -> throw ApiFailure.NotFound()
                409 -> throw ApiFailure.Conflict()
                in 300..399 -> throw ApiFailure.InvalidResponse()
                else -> throw ApiFailure.Http(response.status.value)
            }
    }

    private suspend inline fun <T> safeRequest(block: () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiFailure) {
        throw e
    } catch (_: HttpRequestTimeoutException) {
        throw ApiFailure.Timeout()
    } catch (_: ConnectTimeoutException) {
        throw ApiFailure.Timeout()
    } catch (_: SocketTimeoutException) {
        throw ApiFailure.Timeout()
    } catch (_: SerializationException) {
        throw ApiFailure.InvalidResponse()
    } catch (_: io.ktor.serialization.ContentConvertException) {
        throw ApiFailure.InvalidResponse()
    } catch (_: io.ktor.client.call.NoTransformationFoundException) {
        throw ApiFailure.InvalidResponse()
    } catch (_: Exception) {
        // Never expose a transport exception's URL, headers, response or nested causes.
        throw ApiFailure.Connection()
    }

    override fun close() {
        try { client.close() } finally { client.engine.close() }
    }
}
