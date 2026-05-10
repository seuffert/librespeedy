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
    /**
     * First IP address resolved from the server's hostname during the DNS filter step
     * ([org.seuffert.librespeedy.PublicServerListLoader.filterByDns]), stored as a
     * dotted-decimal or colon-separated string (e.g. "93.184.216.34" or "2606:2800::1").
     *
     * `null` for manually entered custom servers or if population was skipped.
     *
     * **Upcoming use**: this IP is the primary input for the MaxMind GeoLite2
     * country-lookup integration.  Once that iteration lands, [countryCode] will be
     * derived from this value.  The server-selection sheet already has a flag
     * placeholder slot that will render the real flag emoji as soon as [countryCode]
     * is non-null.
     */
    val resolvedIp: String? = null,
    /**
     * ISO 3166-1 alpha-2 country code for the server's location (e.g. "DE", "US").
     *
     * **Always `null` in this release.**
     *
     * Will be populated by the MaxMind GeoLite2 integration in a future iteration.
     * The server-selection UI already renders a "🌐" placeholder in the flag slot
     * and will switch to the real country flag emoji automatically once this field
     * is non-null — no further UI changes required.
     *
     * Derived from [resolvedIp] via an offline GeoLite2 database lookup.
     */
    val countryCode: String? = null,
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
        /**
         * First resolved IP for this server; passed through from
         * [org.seuffert.librespeedy.PublicServerListLoader.filterByDns].
         * `null` for custom servers.
         */
        resolvedIp: String? = null,
        /**
         * ISO 3166-1 alpha-2 country code placeholder.  Always `null` until the
         * MaxMind GeoLite2 integration is added.
         */
        countryCode: String? = null,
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
            resolvedIp = resolvedIp,
            countryCode = countryCode,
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


