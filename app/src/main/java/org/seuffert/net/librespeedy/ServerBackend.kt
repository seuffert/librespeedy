package org.seuffert.net.librespeedy

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

data class ServerEndpointOverrides(
    val download: String? = null,
    val upload: String? = null,
    val ping: String? = null,
    val getIp: String? = null,
)

data class ResolvedServerBackend(
    val name: String,
    val rawBaseUrl: String,
    val baseUrl: HttpUrl,
    val endpointOverrides: ServerEndpointOverrides,
    val downloadUrl: HttpUrl,
    val uploadUrl: HttpUrl,
    val pingUrl: HttpUrl,
    val getIpUrl: HttpUrl,
)

object ServerBackendResolver {
    private const val DEFAULT_DOWNLOAD_ENDPOINT = "garbage.php"
    private const val DEFAULT_UPLOAD_ENDPOINT = "empty.php"
    private const val DEFAULT_PING_ENDPOINT = "empty.php"
    private const val DEFAULT_GET_IP_ENDPOINT = "getIP.php"

    fun resolve(
        name: String,
        rawBaseUrl: String,
        endpointOverrides: ServerEndpointOverrides = ServerEndpointOverrides(),
    ): ResolvedServerBackend {
        val normalizedBaseUrl = normalizeBaseUrl(rawBaseUrl)
        return ResolvedServerBackend(
            name = name,
            rawBaseUrl = rawBaseUrl,
            baseUrl = normalizedBaseUrl,
            endpointOverrides = endpointOverrides,
            downloadUrl = resolveEndpoint(normalizedBaseUrl, endpointOverrides.download, DEFAULT_DOWNLOAD_ENDPOINT),
            uploadUrl = resolveEndpoint(normalizedBaseUrl, endpointOverrides.upload, DEFAULT_UPLOAD_ENDPOINT),
            pingUrl = resolveEndpoint(normalizedBaseUrl, endpointOverrides.ping, DEFAULT_PING_ENDPOINT),
            getIpUrl = resolveEndpoint(normalizedBaseUrl, endpointOverrides.getIp, DEFAULT_GET_IP_ENDPOINT),
        )
    }

    internal fun normalizeBaseUrl(serverUrl: String): HttpUrl {
        val url = serverUrl.trim().trimEnd('/')

        val httpUrl = try {
            url.toHttpUrl()
        } catch (e: IllegalArgumentException) {
            throw SpeedTestException("Invalid URL format: ${e.message}")
        }

        if (httpUrl.scheme != "http" && httpUrl.scheme != "https") {
            throw SpeedTestException("URL must use http:// or https:// scheme, got: ${httpUrl.scheme}")
        }

        val path = httpUrl.encodedPath
        return if (path.endsWith("/backend") || path == "/backend") {
            httpUrl
        } else {
            httpUrl.newBuilder().addPathSegment("backend").build()
        }
    }

    private fun resolveEndpoint(baseUrl: HttpUrl, override: String?, defaultPathSegment: String): HttpUrl {
        val raw = override?.trim().orEmpty()
        if (raw.isEmpty()) {
            return baseUrl.newBuilder().addPathSegment(defaultPathSegment).build()
        }

        val backendDirectoryBase = if (baseUrl.encodedPath.endsWith("/")) {
            baseUrl
        } else {
            baseUrl.newBuilder().addPathSegment("").build()
        }

        val resolved = backendDirectoryBase.resolve(raw)
            ?: throw SpeedTestException("Invalid endpoint URL: $raw")

        if (resolved.scheme != "http" && resolved.scheme != "https") {
            throw SpeedTestException("Endpoint must use http:// or https:// scheme, got: ${resolved.scheme}")
        }

        return resolved
    }
}


