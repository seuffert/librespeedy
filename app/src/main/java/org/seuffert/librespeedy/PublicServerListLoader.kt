package org.seuffert.librespeedy

import android.util.Log
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray

/** URL of the official sponsored public LibreSpeed server list. */
const val PUBLIC_SERVER_LIST_URL = "https://librespeed.org/backend-servers/servers.php"

/**
 * The result of a [PublicServerListLoader.load] call.
 *
 * @property servers Servers that passed all three stages: JSON parse, DNS resolution, **and** a
 *   successful HTTP ping probe (i.e. `pingMs` is always non-null here).
 * @property totalParsed Number of entries successfully parsed from JSON before DNS filtering
 *   (entries dropped at parse time are not counted).
 */
data class PublicServerListResult(val servers: List<ResolvedServerBackend>, val totalParsed: Int)

/**
 * Loads, parses, and DNS-validates the official sponsored public LibreSpeed server list from
 * [PUBLIC_SERVER_LIST_URL].
 *
 * Pipeline per [load] call:
 * 1. HTTP GET → raw JSON body.
 * 2. JSON parse → list of [ResolvedServerBackend] (malformed entries skipped).
 * 3. Parallel DNS lookup for every hostname (up to [DNS_CONCURRENCY] in flight); servers whose
 *    hostname does not resolve to at least one address are dropped. 3b. Country code enrichment via
 *    the bundled DB-IP database (offline, O(n) fast). Populates [ResolvedServerBackend.countryCode]
 *    from [ResolvedServerBackend.resolvedIp].
 *
 * Only one fetch+parse+filter operation runs at a time thanks to a [Mutex]. Concurrent callers wait
 * for the in-flight operation to complete.
 *
 * @throws SpeedTestException on network failure, a non-2xx HTTP status, or a malformed top-level
 *   JSON response.
 */
@Singleton
class PublicServerListLoader
@Inject
constructor(
    private val okHttpClient: OkHttpClient,
    private val dnsResolver: DnsResolver,
    private val pinger: Pinger,
    private val countryLookup: CountryLookupRepository,
) {
    private val mutex = Mutex()

    /**
     * Fetches, parses, and DNS-filters the public server list.
     *
     * @param url The URL to fetch; defaults to [PUBLIC_SERVER_LIST_URL].
     * @param onDnsProgress Called after each DNS lookup with `(completedSoFar, total)`. Invoked
     *   from a background thread — [kotlinx.coroutines.flow.MutableStateFlow] callers may update
     *   state directly.
     * @param onPingProgress Called after each latency probe with `(completedSoFar, total)`. Same
     *   threading contract as [onDnsProgress].
     * @return [PublicServerListResult] containing DNS-validated servers (each with
     *   [ResolvedServerBackend.pingMs] set from the latency probe) and the pre-filter total.
     * @throws SpeedTestException on network or JSON errors.
     */
    suspend fun load(
        url: String = PUBLIC_SERVER_LIST_URL,
        onDnsProgress: ((checked: Int, total: Int) -> Unit)? = null,
        onPingProgress: ((checked: Int, total: Int) -> Unit)? = null,
    ): PublicServerListResult =
        mutex.withLock {
            withContext(Dispatchers.IO) {
                // ── Step 1: HTTP fetch ────────────────────────────────────────
                Log.d(TAG, "load() acquiring mutex, fetching: $url")
                val request = Request.Builder().url(url).build()
                val body =
                    try {
                        Log.d(TAG, "load() sending HTTP GET → $url")
                        okHttpClient.newCall(request).execute().use { response ->
                            Log.d(TAG, "load() HTTP ${response.code} received from $url")
                            if (!response.isSuccessful) {
                                Log.e(
                                    TAG,
                                    "load() non-2xx response: HTTP ${response.code} from $url",
                                )
                                throw SpeedTestException(
                                    "Server list fetch failed: HTTP ${response.code}"
                                )
                            }
                            val bodyText = response.body.string()
                            Log.d(TAG, "load() body received: ${bodyText.length} chars")
                            bodyText
                        }
                    } catch (e: SpeedTestException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "load() network error: ${e.message}", e)
                        throw SpeedTestException(
                            "Failed to fetch server list: ${e.message}",
                            cause = e,
                        )
                    }

                // ── Step 2: JSON parse ────────────────────────────────────────
                val parsed = parseServerList(body)

                // ── Step 3: DNS filter ────────────────────────────────────────
                Log.d(TAG, "load() starting DNS filter for ${parsed.size} servers")
                val filtered = filterByDns(parsed, onDnsProgress)
                Log.d(
                    TAG,
                    "load() DNS filter complete: ${filtered.size}/${parsed.size} servers passed",
                )

                // ── Step 3b: Country code enrichment ─────────────────────────
                // Offline DB-IP lookup using the resolved IP from the DNS step.
                // Returns null for any IP not found in the database (private/
                // reserved ranges, etc.), which is handled gracefully by the UI.
                val withCountry =
                    filtered.map { server ->
                        server.copy(countryCode = countryLookup.lookupCountry(server.resolvedIp))
                    }
                Log.d(
                    TAG,
                    "load() country enrichment complete: " +
                        "${withCountry.count { it.countryCode != null }}/${withCountry.size} servers have a country code",
                )

                // ── Step 4: Latency probe ─────────────────────────────────────
                Log.d(TAG, "load() starting latency probes for ${withCountry.size} servers")
                val probed = probeLatency(withCountry, onPingProgress)
                val reachable = probed.filter { it.pingMs != null }
                Log.d(
                    TAG,
                    "load() latency probes complete: ${reachable.size} responded, " +
                        "${probed.size - reachable.size} timed out / failed — excluded",
                )

                PublicServerListResult(servers = reachable, totalParsed = parsed.size)
            }
        }

    /**
     * Parses a JSON string conforming to the LibreSpeed public server list format.
     *
     * `internal` so it can be tested without a live network.
     */
    internal fun parseServerList(json: String): List<ResolvedServerBackend> {
        Log.d(TAG, "parseServerList() called, input length=${json.length} chars")
        val array =
            try {
                JSONArray(json)
            } catch (e: Exception) {
                Log.e(TAG, "parseServerList() JSON parse failed: ${e.message}", e)
                throw SpeedTestException("Invalid server list JSON: ${e.message}", cause = e)
            }

        Log.d(TAG, "parseServerList() JSON array contains ${array.length()} entries")
        var skipped = 0

        val result = buildList {
            for (i in 0 until array.length()) {
                val entry = array.getJSONObject(i)
                try {
                    val serverRawUrl = entry.getString("server").trim()
                    val serverBase = serverRawUrl.toHttpUrl()

                    val sponsorUrlRaw =
                        entry.optString("sponsorURL").takeIf { it.isNotEmpty() && it != "NULL" }

                    add(
                        ServerBackendResolver.resolve(
                            name = entry.getString("name"),
                            rawBaseUrl = serverRawUrl,
                            endpointOverrides =
                                ServerEndpointOverrides(
                                    download =
                                        resolvePublicEndpoint(serverBase, entry.getString("dlURL")),
                                    upload =
                                        resolvePublicEndpoint(serverBase, entry.getString("ulURL")),
                                    ping =
                                        resolvePublicEndpoint(
                                            serverBase,
                                            entry.getString("pingURL"),
                                        ),
                                    getIp =
                                        resolvePublicEndpoint(
                                            serverBase,
                                            entry.getString("getIpURL"),
                                        ),
                                ),
                            id = entry.getInt("id"),
                            sponsorName = entry.optString("sponsorName").takeIf { it.isNotEmpty() },
                            sponsorURL = sponsorUrlRaw,
                        )
                    )
                } catch (ignored: Exception) {
                    // Resilient parser: skip individual malformed entries rather than
                    // failing the entire list load.
                    skipped++
                    val serverHint =
                        runCatching { entry.optString("server") }.getOrDefault("<unreadable>")
                    Log.w(
                        TAG,
                        "parseServerList() skipping entry[$i] server='$serverHint': ${ignored.message}",
                        ignored,
                    )
                }
            }
        }

        Log.d(
            TAG,
            "parseServerList() done: ${result.size} servers accepted, $skipped skipped " +
                "(${array.length()} total in response)",
        )
        return result
    }

    /**
     * Performs concurrent DNS lookups for every server's hostname and returns only those that
     * resolved to at least one address.
     *
     * Up to [DNS_CONCURRENCY] lookups run in parallel. The [onProgress] callback is invoked (from a
     * background thread) after every completed lookup so the UI can show a live counter.
     *
     * The first resolved [InetAddress] is stored in [ResolvedServerBackend.resolvedIp] as a string
     * for each passing server. IPv4 addresses are preferred over IPv6 — if both are returned by the
     * resolver the [Inet4Address] is chosen; IPv6 is used only when no IPv4 is available. This IP
     * address is then used by the country-enrichment step in [load] to populate
     * [ResolvedServerBackend.countryCode] via the bundled DB-IP database.
     *
     * `internal` for direct testing with a controlled [DnsResolver] fake.
     */
    internal suspend fun filterByDns(
        servers: List<ResolvedServerBackend>,
        onProgress: ((checked: Int, total: Int) -> Unit)? = null,
    ): List<ResolvedServerBackend> = coroutineScope {
        val semaphore = Semaphore(DNS_CONCURRENCY)
        val checkedCount = AtomicInteger(0)
        val total = servers.size

        Log.d(TAG, "filterByDns() checking $total hostnames (concurrency=$DNS_CONCURRENCY)")

        servers
            .map { server ->
                async {
                    semaphore.withPermit {
                        val hostname = server.baseUrl.host
                        val addresses: List<InetAddress>? = dnsResolver.lookup(hostname)
                        val n = checkedCount.incrementAndGet()
                        onProgress?.invoke(n, total)
                        if (!addresses.isNullOrEmpty()) {
                            // Prefer IPv4 for country lookup — DB-IP coverage is more
                            // complete for IPv4, and MMDB IPv4 trees are faster to walk.
                            // Fall back to IPv6 only if no IPv4 address was resolved.
                            val preferred =
                                addresses.firstOrNull { it is Inet4Address } ?: addresses.first()
                            val resolvedIp = preferred.hostAddress
                            Log.d(
                                TAG,
                                "filterByDns() [$n/$total] OK   : $hostname → $resolvedIp (${server.name})",
                            )
                            server.copy(resolvedIp = resolvedIp)
                        } else {
                            Log.w(
                                TAG,
                                "filterByDns() [$n/$total] FAIL : $hostname (${server.name}) — excluded",
                            )
                            null
                        }
                    }
                }
            }
            .awaitAll()
            .filterNotNull()
    }

    /**
     * Performs a single HTTP GET to each server's [ResolvedServerBackend.pingUrl] and annotates it
     * with the measured round-trip time in milliseconds.
     *
     * Probes run concurrently (up to [PING_CONCURRENCY] in flight). Servers that time out or return
     * an error receive `pingMs = null`. **This method does not filter**; [load] is responsible for
     * discarding servers with `pingMs == null` after this step.
     *
     * `internal` for direct testing with a controlled [Pinger] fake.
     *
     * @param servers Servers to probe (typically the DNS-filtered list from [filterByDns]).
     * @param onProgress Called after every completed probe with `(completedSoFar, total)`.
     */
    internal suspend fun probeLatency(
        servers: List<ResolvedServerBackend>,
        onProgress: ((checked: Int, total: Int) -> Unit)? = null,
    ): List<ResolvedServerBackend> = coroutineScope {
        val semaphore = Semaphore(PING_CONCURRENCY)
        val checkedCount = AtomicInteger(0)
        val total = servers.size

        Log.d(TAG, "probeLatency() probing $total servers (concurrency=$PING_CONCURRENCY)")

        servers
            .map { server ->
                async {
                    semaphore.withPermit {
                        val pingUrl = server.pingUrl.toString()
                        val ms = pinger.probe(pingUrl)
                        val n = checkedCount.incrementAndGet()
                        onProgress?.invoke(n, total)
                        if (ms != null) {
                            Log.d(
                                TAG,
                                "probeLatency() [$n/$total] ${ms}ms : ${server.baseUrl.host} (${server.name})",
                            )
                        } else {
                            Log.w(
                                TAG,
                                "probeLatency() [$n/$total] TIMEOUT: ${server.baseUrl.host} (${server.name}) — pingMs=null",
                            )
                        }
                        server.copy(pingMs = ms)
                    }
                }
            }
            .awaitAll()
    }

    /**
     * Resolves [relativePath] against [serverBase], treating [serverBase] as a directory root
     * (appends a trailing slash if absent before resolving).
     *
     * Absolute `http`/`https` paths are returned unchanged (RFC-3986).
     *
     * @throws SpeedTestException if resolution fails or yields a non-http(s) scheme.
     */
    private fun resolvePublicEndpoint(serverBase: HttpUrl, relativePath: String): String {
        val trimmed = relativePath.trim()
        val dirBase =
            if (serverBase.encodedPath.endsWith("/")) {
                serverBase
            } else {
                serverBase.newBuilder().addPathSegment("").build()
            }
        val resolved =
            dirBase.resolve(trimmed)
                ?: throw SpeedTestException(
                    "Cannot resolve endpoint '$trimmed' against '$serverBase'"
                )
        if (resolved.scheme != "http" && resolved.scheme != "https") {
            throw SpeedTestException(
                "Resolved endpoint must use http:// or https://, got: ${resolved.scheme}"
            )
        }
        return resolved.toString()
    }

    companion object {
        private const val TAG = "LSP-ServerList"

        /**
         * Maximum number of concurrent DNS lookups during the filter step. High enough to keep the
         * check fast on the ~40-entry public list without flooding the resolver.
         */
        private const val DNS_CONCURRENCY = 8

        /**
         * Maximum number of concurrent HTTP latency probes. Intentionally lower than
         * [DNS_CONCURRENCY] to avoid hammering production endpoints with a burst of simultaneous
         * connections.
         */
        private const val PING_CONCURRENCY = 5
    }
}
