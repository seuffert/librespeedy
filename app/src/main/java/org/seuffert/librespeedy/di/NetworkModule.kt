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
     * [InetAddress.getAllByName].  Any exception (NXDOMAIN, timeout, …) is
     * caught and reported as a failed lookup so the loader can filter silently.
     */
    @Provides
    @Singleton
    fun provideDnsResolver(): DnsResolver = DnsResolver { hostname ->
        try {
            InetAddress.getAllByName(hostname).isNotEmpty()
        } catch (_: Exception) {
            false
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
