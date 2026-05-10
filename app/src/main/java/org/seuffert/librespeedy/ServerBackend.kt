package org.seuffert.librespeedy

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
    /** Numeric server ID from the public LibreSpeed server list; null for custom servers. */
    val id: Int? = null,
    /** Name of the sponsor as provided by the public server list; null for custom servers. */
    val sponsorName: String? = null,
    /** URL of the sponsor as provided by the public server list; null if unset or custom server. */
    val sponsorURL: String? = null,
    /**
     * Round-trip time to the server's [pingUrl] endpoint in milliseconds,
     * measured once after the public server list is loaded and DNS-validated.
     * `null` for custom servers or if the probe failed / timed out.
     * Use this to rank servers by latency and pre-select the fastest one.
     */
    val pingMs: Long? = null,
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
        id: Int? = null,
        sponsorName: String? = null,
        sponsorURL: String? = null,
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
            id = id,
            sponsorName = sponsorName,
            sponsorURL = sponsorURL,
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


