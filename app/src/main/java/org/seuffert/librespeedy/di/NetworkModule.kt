package org.seuffert.librespeedy.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import okhttp3.Request
import org.seuffert.librespeedy.DnsResolver
import org.seuffert.librespeedy.Pinger
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient {
        return OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .cache(null)
            .build()
    }

    /**
     * Provides the production [DnsResolver] that delegates to
     * [InetAddress.getAllByName].
     *
     * Returns the full list of resolved addresses on success so that
     * [org.seuffert.librespeedy.PublicServerListLoader.filterByDns] can capture
     * the first address and store it in
     * [org.seuffert.librespeedy.ResolvedServerBackend.resolvedIp] for the
     * upcoming MaxMind GeoLite2 country-lookup iteration.
     *
     * Any exception (NXDOMAIN, network error, timeout, …) is caught and returned
     * as `null` so the loader can drop the server silently.
     */
    @Provides
    @Singleton
    fun provideDnsResolver(): DnsResolver = DnsResolver { hostname ->
        try {
            InetAddress.getAllByName(hostname).toList().takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Provides the production [Pinger] backed by its own dedicated [OkHttpClient]
     * with intentionally short timeouts (3 s connect + read, 4 s total call).
     *
     * A separate client is used instead of the shared benchmark client so that
     * the tight timeouts do not interfere with ongoing speed tests or the server
     * list fetch.
     *
     * Each probe follows a two-request pattern:
     * 1. **Warmup** — an unmetered GET that establishes the TCP + TLS connection
     *    and parks it in OkHttp's connection pool.  Errors are silently swallowed;
     *    the measurement request runs regardless.
     * 2. **Measurement** — a second GET on the warm keep-alive socket, timed from
     *    the moment the request is dispatched to the last byte of the response.
     *    This reflects pure application-layer RTT, comparable to the values
     *    reported by [org.seuffert.librespeedy.SpeedTestEngine.measurePing].
     *
     * Without the warmup, the probe would measure TCP + TLS handshake overhead
     * (typically 3–4 RTTs for HTTPS), producing values 3–4× higher than the
     * in-test ping and making server ranking misleading.
     */
    @Provides
    @Singleton
    fun providePinger(): Pinger {
        val client = OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .callTimeout(4, TimeUnit.SECONDS)
            .build()
        return Pinger { urlString ->
            try {
                val request = Request.Builder().url(urlString).build()

                // Step 1: warmup — establishes TCP + TLS; result discarded.
                try {
                    client.newCall(request).execute().use { it.body.string() }
                } catch (_: Exception) {
                    // If the warmup fails the connection may still be available
                    // for the measurement attempt; proceed regardless.
                }

                // Step 2: measurement on the warm keep-alive connection.
                val startNs = System.nanoTime()
                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        response.body.string() // consume to release connection back to pool
                        (System.nanoTime() - startNs) / 1_000_000L
                    } else {
                        null
                    }
                }
            } catch (_: Exception) {
                null
            }
        }
    }
}
