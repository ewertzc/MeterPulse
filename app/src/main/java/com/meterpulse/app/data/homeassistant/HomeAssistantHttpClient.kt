package com.meterpulse.app.data.homeassistant

import com.meterpulse.app.domain.homeassistant.HaSyncErrorCode
import com.meterpulse.app.domain.homeassistant.HomeAssistantErrorSanitizer
import com.meterpulse.app.domain.homeassistant.HomeAssistantLimits
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.SSLException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface HaHttpResponse {
    data class Success(val body: String) : HaHttpResponse
    data class Failure(
        val errorCode: HaSyncErrorCode,
        val httpStatus: Int? = null,
        val sanitizedDetail: String? = null,
    ) : HaHttpResponse
}

/**
 * Defensive local-only HTTP client for Home Assistant REST API (`GET /api/` & `GET /api/states`).
 *
 * - Enforces short connect/read timeouts (`<= 10s`) and strict streaming byte limits.
 * - Disables automatic redirects (`instanceFollowRedirects = false`) so the Authorization
 *   header is never forwarded to an unexpected host.
 * - Never logs request headers, tokens, or response bodies.
 */
@Singleton
class HomeAssistantHttpClient @Inject constructor() {

    suspend fun pingApi(normalizedBaseUrl: String, token: String): HaHttpResponse =
        executeGet(
            endpointUrl = "$normalizedBaseUrl/api/",
            token = token,
            maxResponseBytes = HomeAssistantLimits.MAX_API_PING_BYTES,
        )

    suspend fun fetchStatesJson(normalizedBaseUrl: String, token: String): HaHttpResponse =
        executeGet(
            endpointUrl = "$normalizedBaseUrl/api/states",
            token = token,
            maxResponseBytes = HomeAssistantLimits.MAX_STATES_RESPONSE_BYTES,
        )

    private suspend fun executeGet(
        endpointUrl: String,
        token: String,
        maxResponseBytes: Long,
    ): HaHttpResponse = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            val url = URL(endpointUrl)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = HomeAssistantLimits.CONNECT_TIMEOUT_MS
                readTimeout = HomeAssistantLimits.READ_TIMEOUT_MS
                instanceFollowRedirects = false
                useCaches = false
                doInput = true
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Cache-Control", "no-cache")
            }

            val statusCode = connection.responseCode
            when (statusCode) {
                in 200..299 -> {
                    val contentLength = connection.contentLengthLong
                    if (contentLength > maxResponseBytes) {
                        return@withContext HaHttpResponse.Failure(
                            errorCode = HaSyncErrorCode.RESPONSE_TOO_LARGE,
                        )
                    }
                    val body = readBoundedUtf8(connection.inputStream, maxResponseBytes)
                        ?: return@withContext HaHttpResponse.Failure(
                            errorCode = HaSyncErrorCode.RESPONSE_TOO_LARGE,
                        )
                    HaHttpResponse.Success(body)
                }

                401 -> HaHttpResponse.Failure(
                    errorCode = HaSyncErrorCode.UNAUTHORIZED,
                    httpStatus = statusCode,
                )

                403 -> HaHttpResponse.Failure(
                    errorCode = HaSyncErrorCode.FORBIDDEN,
                    httpStatus = statusCode,
                )

                404 -> HaHttpResponse.Failure(
                    errorCode = HaSyncErrorCode.NOT_FOUND,
                    httpStatus = statusCode,
                )

                else -> HaHttpResponse.Failure(
                    errorCode = HaSyncErrorCode.HTTP_ERROR,
                    httpStatus = statusCode,
                    sanitizedDetail = "HTTP $statusCode",
                )
            }
        } catch (ex: SocketTimeoutException) {
            HaHttpResponse.Failure(
                errorCode = HaSyncErrorCode.TIMEOUT,
                sanitizedDetail = HomeAssistantErrorSanitizer.sanitize(ex.message, token),
            )
        } catch (ex: SSLException) {
            HaHttpResponse.Failure(
                errorCode = HaSyncErrorCode.TLS_ERROR,
                sanitizedDetail = HomeAssistantErrorSanitizer.sanitize(ex.message, token),
            )
        } catch (ex: UnknownHostException) {
            HaHttpResponse.Failure(
                errorCode = HaSyncErrorCode.UNREACHABLE,
                sanitizedDetail = HomeAssistantErrorSanitizer.sanitize(ex.message, token),
            )
        } catch (ex: ConnectException) {
            HaHttpResponse.Failure(
                errorCode = HaSyncErrorCode.UNREACHABLE,
                sanitizedDetail = HomeAssistantErrorSanitizer.sanitize(ex.message, token),
            )
        } catch (ex: NoRouteToHostException) {
            HaHttpResponse.Failure(
                errorCode = HaSyncErrorCode.UNREACHABLE,
                sanitizedDetail = HomeAssistantErrorSanitizer.sanitize(ex.message, token),
            )
        } catch (ex: IOException) {
            val msg = ex.message.orEmpty()
            val errorCode = if (msg.contains("CLEARTEXT", ignoreCase = true)) {
                HaSyncErrorCode.CLEARTEXT_BLOCKED
            } else {
                HaSyncErrorCode.UNREACHABLE
            }
            HaHttpResponse.Failure(
                errorCode = errorCode,
                sanitizedDetail = HomeAssistantErrorSanitizer.sanitize(msg, token),
            )
        } catch (ex: Exception) {
            HaHttpResponse.Failure(
                errorCode = HaSyncErrorCode.UNKNOWN,
                sanitizedDetail = HomeAssistantErrorSanitizer.sanitize(ex.message, token),
            )
        } finally {
            connection?.disconnect()
        }
    }

    private fun readBoundedUtf8(stream: InputStream, maxBytes: Long): String? {
        stream.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                total += read
                if (total > maxBytes) {
                    return null
                }
                output.write(buffer, 0, read)
            }
            return output.toString(Charsets.UTF_8.name())
        }
    }
}
