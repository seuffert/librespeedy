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
     * list fetch.  Probes are fire-and-forget GET requests to `empty.php`; the
     * response body is discarded immediately.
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
                val startNs = System.nanoTime()
                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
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
