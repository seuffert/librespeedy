package org.seuffert.librespeedy

import org.junit.Assert.assertEquals
import org.junit.Test

class ServerBackendResolverTest {

    @Test
    fun `resolve should apply default endpoint urls`() {
        val backend =
            ServerBackendResolver.resolve(name = "Default", rawBaseUrl = "https://example.com")

        assertEquals("https://example.com/backend", backend.baseUrl.toString())
        assertEquals("https://example.com/backend/garbage.php", backend.downloadUrl.toString())
        assertEquals("https://example.com/backend/empty.php", backend.uploadUrl.toString())
        assertEquals("https://example.com/backend/empty.php", backend.pingUrl.toString())
        assertEquals("https://example.com/backend/getIP.php", backend.getIpUrl.toString())
    }

    @Test
    fun `resolve should keep raw override strings and resolve relative endpoints`() {
        val backend =
            ServerBackendResolver.resolve(
                name = "Custom",
                rawBaseUrl = "https://example.com/librespeed",
                endpointOverrides =
                    ServerEndpointOverrides(
                        download = "dl.php",
                        upload = "ul.php",
                        ping = "probe/ping.php",
                        getIp = "ip.php",
                    ),
            )

        assertEquals("dl.php", backend.endpointOverrides.download)
        assertEquals("ul.php", backend.endpointOverrides.upload)
        assertEquals("probe/ping.php", backend.endpointOverrides.ping)
        assertEquals("ip.php", backend.endpointOverrides.getIp)

        assertEquals(
            "https://example.com/librespeed/backend/dl.php",
            backend.downloadUrl.toString(),
        )
        assertEquals("https://example.com/librespeed/backend/ul.php", backend.uploadUrl.toString())
        assertEquals(
            "https://example.com/librespeed/backend/probe/ping.php",
            backend.pingUrl.toString(),
        )
        assertEquals("https://example.com/librespeed/backend/ip.php", backend.getIpUrl.toString())
    }

    @Test
    fun `resolve should allow absolute endpoint overrides`() {
        val backend =
            ServerBackendResolver.resolve(
                name = "Absolute",
                rawBaseUrl = "https://example.com",
                endpointOverrides =
                    ServerEndpointOverrides(ping = "https://probe.example.net/ping.php"),
            )

        assertEquals("https://probe.example.net/ping.php", backend.pingUrl.toString())
    }

    @Test(expected = SpeedTestException::class)
    fun `resolve should reject invalid base url`() {
        ServerBackendResolver.resolve(name = "Invalid", rawBaseUrl = "not-a-url")
    }

    @Test(expected = SpeedTestException::class)
    fun `resolve should reject unsupported endpoint scheme`() {
        ServerBackendResolver.resolve(
            name = "InvalidEndpoint",
            rawBaseUrl = "https://example.com",
            endpointOverrides = ServerEndpointOverrides(ping = "ftp://example.com/ping.php"),
        )
    }
}
