package org.seuffert.librespeedy

import android.util.Log
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import java.net.InetAddress
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests for [PublicServerListLoader].
 *
 * Network-level behaviour (OkHttp, the Mutex, Dispatchers.IO) is not exercised here; those concerns
 * are integration-test territory. The internal methods parseServerList, filterByDns, and
 * probeLatency are tested directly.
 */
class PublicServerListLoaderTest {

    private lateinit var loader: PublicServerListLoader
    /** No-op country lookup: always returns null (no real DB in unit tests). */
    private val noOpCountryLookup: CountryLookupRepository = mockk {
        every { lookupCountry(any()) } returns null
    }
    /**
     * Default DNS resolver: every hostname resolves to a fake address. Uses
     * [InetAddress.getByAddress] with raw bytes to avoid any real network I/O.
     */
    private val allPassDns = DnsResolver { listOf(fakeInetAddress("93.184.216.34")) }
    /** Default pinger: every probe returns 25 ms. */
    private val fixedPinger = Pinger { 25L }

    @Before
    fun setUp() {
        // android.util.Log throws RuntimeException on the JVM; silence it the same
        // way SpeedTestViewModelTest does.
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.d(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0

        loader =
            PublicServerListLoader(
                okhttp3.OkHttpClient(),
                allPassDns,
                fixedPinger,
                noOpCountryLookup,
            )
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    /**
     * Creates an [InetAddress] from a dotted-decimal IPv4 string without performing any real DNS
     * lookup. Used to supply fake resolved addresses to [DnsResolver] fakes without touching the
     * network.
     */
    private fun fakeInetAddress(dotted: String = "93.184.216.34"): InetAddress {
        val bytes = dotted.split(".").map { it.toInt().toByte() }.toByteArray()
        return InetAddress.getByAddress(bytes)
    }

    private fun serverJson(
        name: String = "Test Server",
        server: String = "https://example.com/backend",
        id: Int = 1,
        dlURL: String = "garbage.php",
        ulURL: String = "empty.php",
        pingURL: String = "empty.php",
        getIpURL: String = "getIP.php",
        sponsorName: String = "ACME",
        sponsorURL: String = "https://acme.example.com",
    ) =
        """
        [{
            "name": "$name",
            "server": "$server",
            "id": $id,
            "dlURL": "$dlURL",
            "ulURL": "$ulURL",
            "pingURL": "$pingURL",
            "getIpURL": "$getIpURL",
            "sponsorName": "$sponsorName",
            "sponsorURL": "$sponsorURL"
        }]
    """
            .trimIndent()

    // -------------------------------------------------------------------------
    // Happy-path: Clouvider-style (server already ends with /backend)
    // -------------------------------------------------------------------------

    @Test
    fun `parseServerList resolves Clouvider-style server with trailing backend segment`() {
        val json =
            serverJson(
                name = "Amsterdam, Netherlands (Clouvider)",
                server = "https://ams.speedtest.clouvider.net/backend",
                id = 51,
                dlURL = "garbage.php",
                ulURL = "empty.php",
                pingURL = "empty.php",
                getIpURL = "getIP.php",
                sponsorName = "Clouvider",
                sponsorURL = "https://www.clouvider.co.uk/",
            )

        val results = loader.parseServerList(json)

        assertEquals(1, results.size)
        val server = results[0]
        assertEquals("Amsterdam, Netherlands (Clouvider)", server.name)
        assertEquals(51, server.id)
        assertEquals("Clouvider", server.sponsorName)
        assertEquals("https://www.clouvider.co.uk/", server.sponsorURL)
        // Endpoint URLs must resolve relative to the raw server root
        assertEquals(
            "https://ams.speedtest.clouvider.net/backend/garbage.php",
            server.downloadUrl.toString(),
        )
        assertEquals(
            "https://ams.speedtest.clouvider.net/backend/empty.php",
            server.uploadUrl.toString(),
        )
        assertEquals(
            "https://ams.speedtest.clouvider.net/backend/empty.php",
            server.pingUrl.toString(),
        )
        assertEquals(
            "https://ams.speedtest.clouvider.net/backend/getIP.php",
            server.getIpUrl.toString(),
        )
    }

    // -------------------------------------------------------------------------
    // Happy-path: Sharktech-style (server has no /backend; paths include it)
    // -------------------------------------------------------------------------

    @Test
    fun `parseServerList resolves Sharktech-style server where dlURL carries backend prefix`() {
        val json =
            serverJson(
                name = "Amsterdam, Netherlands (Sharktech)",
                server = "https://amsspeed.sharktech.net",
                id = 94,
                dlURL = "backend/garbage.php",
                ulURL = "backend/empty.php",
                pingURL = "backend/empty.php",
                getIpURL = "backend/getIP.php",
                sponsorName = "Sharktech",
                sponsorURL = "https://sharktech.net",
            )

        val results = loader.parseServerList(json)

        assertEquals(1, results.size)
        val server = results[0]
        assertEquals("Amsterdam, Netherlands (Sharktech)", server.name)
        assertEquals(94, server.id)
        // Key assertion: no double "backend/backend/" segment
        assertEquals(
            "https://amsspeed.sharktech.net/backend/garbage.php",
            server.downloadUrl.toString(),
        )
        assertEquals(
            "https://amsspeed.sharktech.net/backend/empty.php",
            server.uploadUrl.toString(),
        )
        assertEquals("https://amsspeed.sharktech.net/backend/empty.php", server.pingUrl.toString())
        assertEquals("https://amsspeed.sharktech.net/backend/getIP.php", server.getIpUrl.toString())
    }

    // -------------------------------------------------------------------------
    // Sponsor URL handling
    // -------------------------------------------------------------------------

    @Test
    fun `parseServerList maps literal NULL sponsorURL to null`() {
        val json = serverJson(sponsorURL = "NULL")
        val server = loader.parseServerList(json)[0]
        assertNull(server.sponsorURL)
    }

    @Test
    fun `parseServerList preserves valid sponsorURL`() {
        val json = serverJson(sponsorURL = "https://garr.it")
        val server = loader.parseServerList(json)[0]
        assertEquals("https://garr.it", server.sponsorURL)
    }

    @Test
    fun `parseServerList maps empty sponsorName to null`() {
        val json = serverJson(sponsorName = "")
        val server = loader.parseServerList(json)[0]
        assertNull(server.sponsorName)
    }

    // -------------------------------------------------------------------------
    // Multi-entry list
    // -------------------------------------------------------------------------

    @Test
    fun `parseServerList returns all valid entries from a multi-entry list`() {
        val json =
            """
            [
                {
                    "name": "Server A",
                    "server": "https://a.example.com/backend",
                    "id": 1,
                    "dlURL": "garbage.php",
                    "ulURL": "empty.php",
                    "pingURL": "empty.php",
                    "getIpURL": "getIP.php",
                    "sponsorName": "Sponsor A",
                    "sponsorURL": "https://sponsor-a.example.com"
                },
                {
                    "name": "Server B",
                    "server": "https://b.example.com",
                    "id": 2,
                    "dlURL": "backend/garbage.php",
                    "ulURL": "backend/empty.php",
                    "pingURL": "backend/empty.php",
                    "getIpURL": "backend/getIP.php",
                    "sponsorName": "Sponsor B",
                    "sponsorURL": "NULL"
                }
            ]
        """
                .trimIndent()

        val results = loader.parseServerList(json)

        assertEquals(2, results.size)
        assertEquals("Server A", results[0].name)
        assertEquals(1, results[0].id)
        assertEquals("Server B", results[1].name)
        assertEquals(2, results[1].id)
        assertNull(results[1].sponsorURL)
    }

    // -------------------------------------------------------------------------
    // Resilience: bad entries are skipped, valid entries survive
    // -------------------------------------------------------------------------

    @Test
    fun `parseServerList skips entry with invalid server URL and returns remaining entries`() {
        val json =
            """
            [
                {
                    "name": "Bad Server",
                    "server": "not-a-url",
                    "id": 0,
                    "dlURL": "garbage.php",
                    "ulURL": "empty.php",
                    "pingURL": "empty.php",
                    "getIpURL": "getIP.php",
                    "sponsorName": "",
                    "sponsorURL": "NULL"
                },
                {
                    "name": "Good Server",
                    "server": "https://good.example.com/backend",
                    "id": 42,
                    "dlURL": "garbage.php",
                    "ulURL": "empty.php",
                    "pingURL": "empty.php",
                    "getIpURL": "getIP.php",
                    "sponsorName": "Good Sponsor",
                    "sponsorURL": "https://good-sponsor.example.com"
                }
            ]
        """
                .trimIndent()

        val results = loader.parseServerList(json)

        assertEquals(1, results.size)
        assertEquals("Good Server", results[0].name)
        assertEquals(42, results[0].id)
    }

    // -------------------------------------------------------------------------
    // Error: top-level JSON is not an array
    // -------------------------------------------------------------------------

    @Test(expected = SpeedTestException::class)
    fun `parseServerList throws SpeedTestException for non-array JSON`() {
        loader.parseServerList("""{"error": "not an array"}""")
    }

    @Test(expected = SpeedTestException::class)
    fun `parseServerList throws SpeedTestException for completely invalid JSON`() {
        loader.parseServerList("this is not json at all")
    }

    // -------------------------------------------------------------------------
    // Empty list
    // -------------------------------------------------------------------------

    @Test
    fun `parseServerList returns empty list for empty JSON array`() {
        val results = loader.parseServerList("[]")
        assertTrue(results.isEmpty())
    }

    // -------------------------------------------------------------------------
    // Concurrency: mutex ensures sequential execution
    // -------------------------------------------------------------------------

    @Test
    fun `sequential load calls via parseServerList do not interfere`() {
        val json = serverJson()

        val first = loader.parseServerList(json)
        val second = loader.parseServerList(json)

        assertEquals(1, first.size)
        assertEquals(1, second.size)
        assertEquals(first[0].name, second[0].name)
    }

    @Test
    fun `concurrent coroutine load calls complete without errors`() = runTest {
        val json = serverJson()

        val a = async { loader.parseServerList(json) }
        val b = async { loader.parseServerList(json) }

        val resultsA = a.await()
        val resultsB = b.await()

        assertEquals(1, resultsA.size)
        assertEquals(1, resultsB.size)
    }

    // -------------------------------------------------------------------------
    // DNS filtering via filterByDns()
    // -------------------------------------------------------------------------

    private fun loaderWithDns(dns: DnsResolver) =
        PublicServerListLoader(okhttp3.OkHttpClient(), dns, fixedPinger, noOpCountryLookup)

    private fun loaderWith(dns: DnsResolver = allPassDns, pinger: Pinger = fixedPinger) =
        PublicServerListLoader(okhttp3.OkHttpClient(), dns, pinger, noOpCountryLookup)

    @Test
    fun `filterByDns keeps servers whose hostname resolves`() = runTest {
        val servers =
            loader.parseServerList(serverJson(server = "https://good.example.com/backend"))
        val filtered = loaderWithDns { _ -> listOf(fakeInetAddress()) }.filterByDns(servers)
        assertEquals(1, filtered.size)
    }

    @Test
    fun `filterByDns removes servers whose hostname does not resolve`() = runTest {
        val servers =
            loader.parseServerList(serverJson(server = "https://dead.example.com/backend"))
        val filtered = loaderWithDns { null }.filterByDns(servers)
        assertTrue(filtered.isEmpty())
    }

    @Test
    fun `filterByDns populates resolvedIp with the first resolved address`() = runTest {
        val servers =
            loader.parseServerList(serverJson(server = "https://good.example.com/backend"))
        val filtered =
            loaderWithDns { _ -> listOf(fakeInetAddress("93.184.216.34")) }.filterByDns(servers)

        assertEquals(1, filtered.size)
        // The first address's hostAddress string must be stored on the server.
        assertNotNull(filtered[0].resolvedIp)
        assertEquals("93.184.216.34", filtered[0].resolvedIp)
    }

    @Test
    fun `filterByDns filters mixed list keeping only resolvable servers`() = runTest {
        val json =
            """
            [
                {
                    "name": "Alive",
                    "server": "https://alive.example.com/backend",
                    "id": 1,
                    "dlURL": "garbage.php",
                    "ulURL": "empty.php",
                    "pingURL": "empty.php",
                    "getIpURL": "getIP.php",
                    "sponsorName": "S",
                    "sponsorURL": "NULL"
                },
                {
                    "name": "Dead",
                    "server": "https://dead.example.com/backend",
                    "id": 2,
                    "dlURL": "garbage.php",
                    "ulURL": "empty.php",
                    "pingURL": "empty.php",
                    "getIpURL": "getIP.php",
                    "sponsorName": "S",
                    "sponsorURL": "NULL"
                }
            ]
        """
                .trimIndent()

        val servers = loader.parseServerList(json)
        assertEquals(2, servers.size)

        // Only "alive.example.com" resolves.
        val filtered =
            loaderWithDns { hostname ->
                    if (hostname == "alive.example.com") listOf(fakeInetAddress()) else null
                }
                .filterByDns(servers)

        assertEquals(1, filtered.size)
        assertEquals("Alive", filtered[0].name)
    }

    @Test
    fun `filterByDns invokes progress callback for every server`() = runTest {
        val json =
            """
            [
                {
                    "name": "Server A", "server": "https://a.example.com/backend",
                    "id": 1, "dlURL": "garbage.php", "ulURL": "empty.php",
                    "pingURL": "empty.php", "getIpURL": "getIP.php",
                    "sponsorName": "", "sponsorURL": "NULL"
                },
                {
                    "name": "Server B", "server": "https://b.example.com/backend",
                    "id": 2, "dlURL": "garbage.php", "ulURL": "empty.php",
                    "pingURL": "empty.php", "getIpURL": "getIP.php",
                    "sponsorName": "", "sponsorURL": "NULL"
                }
            ]
        """
                .trimIndent()

        val servers = loader.parseServerList(json)
        val progressEvents = mutableListOf<Pair<Int, Int>>()

        loaderWithDns { _ -> listOf(fakeInetAddress()) }
            .filterByDns(servers) { checked, total -> progressEvents += checked to total }

        // One callback per server; total is always 2.
        assertEquals(2, progressEvents.size)
        assertTrue(progressEvents.all { it.second == 2 })
        // Checked values are 1 and 2 (order may vary due to parallelism).
        assertEquals(setOf(1, 2), progressEvents.map { it.first }.toSet())
    }

    @Test
    fun `filterByDns returns empty list when given empty input`() = runTest {
        val filtered = loaderWithDns { _ -> listOf(fakeInetAddress()) }.filterByDns(emptyList())
        assertTrue(filtered.isEmpty())
    }

    // -------------------------------------------------------------------------
    // Latency probing via probeLatency()
    // -------------------------------------------------------------------------

    @Test
    fun `probeLatency stores measured pingMs on each server`() = runTest {
        val servers = loader.parseServerList(serverJson())
        val probed = loaderWith(pinger = Pinger { 42L }).probeLatency(servers)

        assertEquals(1, probed.size)
        assertEquals(42L, probed[0].pingMs)
    }

    @Test
    fun `probeLatency stores null pingMs when pinger returns null`() = runTest {
        val servers = loader.parseServerList(serverJson())
        val probed = loaderWith(pinger = { null }).probeLatency(servers)

        assertEquals(1, probed.size)
        assertNull(probed[0].pingMs)
    }

    @Test
    fun `probeLatency preserves all servers regardless of probe outcome`() = runTest {
        val json =
            """
            [
                {
                    "name": "Fast", "server": "https://fast.example.com/backend",
                    "id": 1, "dlURL": "garbage.php", "ulURL": "empty.php",
                    "pingURL": "empty.php", "getIpURL": "getIP.php",
                    "sponsorName": "", "sponsorURL": "NULL"
                },
                {
                    "name": "Slow", "server": "https://slow.example.com/backend",
                    "id": 2, "dlURL": "garbage.php", "ulURL": "empty.php",
                    "pingURL": "empty.php", "getIpURL": "getIP.php",
                    "sponsorName": "", "sponsorURL": "NULL"
                }
            ]
        """
                .trimIndent()

        val servers = loader.parseServerList(json)
        // fast.example.com responds; slow.example.com times out.
        val probed =
            loaderWith(pinger = Pinger { url -> if ("fast" in url) 15L else null })
                .probeLatency(servers)

        assertEquals(2, probed.size)
        val fast = probed.first { it.name == "Fast" }
        val slow = probed.first { it.name == "Slow" }
        assertEquals(15L, fast.pingMs)
        assertNull(slow.pingMs)
    }

    @Test
    fun `probeLatency invokes progress callback for every server`() = runTest {
        val json =
            """
            [
                {
                    "name": "A", "server": "https://a.example.com/backend",
                    "id": 1, "dlURL": "garbage.php", "ulURL": "empty.php",
                    "pingURL": "empty.php", "getIpURL": "getIP.php",
                    "sponsorName": "", "sponsorURL": "NULL"
                },
                {
                    "name": "B", "server": "https://b.example.com/backend",
                    "id": 2, "dlURL": "garbage.php", "ulURL": "empty.php",
                    "pingURL": "empty.php", "getIpURL": "getIP.php",
                    "sponsorName": "", "sponsorURL": "NULL"
                }
            ]
        """
                .trimIndent()

        val servers = loader.parseServerList(json)
        val events = mutableListOf<Pair<Int, Int>>()
        loaderWith().probeLatency(servers) { n, total -> events += n to total }

        assertEquals(2, events.size)
        assertTrue(events.all { it.second == 2 })
        assertEquals(setOf(1, 2), events.map { it.first }.toSet())
    }

    @Test
    fun `probeLatency returns empty list when given empty input`() = runTest {
        val probed = loaderWith().probeLatency(emptyList())
        assertTrue(probed.isEmpty())
    }

    @Test
    fun `probed servers can be sorted by pingMs ascending for best-server selection`() = runTest {
        val json =
            """
            [
                {"name":"C","server":"https://c.example.com/backend","id":3,
                 "dlURL":"garbage.php","ulURL":"empty.php","pingURL":"empty.php",
                 "getIpURL":"getIP.php","sponsorName":"","sponsorURL":"NULL"},
                {"name":"A","server":"https://a.example.com/backend","id":1,
                 "dlURL":"garbage.php","ulURL":"empty.php","pingURL":"empty.php",
                 "getIpURL":"getIP.php","sponsorName":"","sponsorURL":"NULL"},
                {"name":"B","server":"https://b.example.com/backend","id":2,
                 "dlURL":"garbage.php","ulURL":"empty.php","pingURL":"empty.php",
                 "getIpURL":"getIP.php","sponsorName":"","sponsorURL":"NULL"}
            ]
        """
                .trimIndent()

        val pings = mapOf("c.example.com" to 80L, "a.example.com" to 12L, "b.example.com" to 45L)
        val servers = loader.parseServerList(json)
        val probed =
            loaderWith(
                    pinger =
                        Pinger { url -> pings.entries.firstOrNull { url.contains(it.key) }?.value }
                )
                .probeLatency(servers)

        val best = probed.filter { it.pingMs != null }.minByOrNull { it.pingMs!! }
        assertEquals("A", best?.name)
        assertEquals(12L, best?.pingMs)
    }
}
