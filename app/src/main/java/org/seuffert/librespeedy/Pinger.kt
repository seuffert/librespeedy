package org.seuffert.librespeedy

/**
 * Abstraction over a single-shot HTTP latency probe, injected into
 * [PublicServerListLoader].
 *
 * Keeping this as a `fun interface` makes it trivial to replace with a fake in
 * unit tests — no mocking framework required.
 *
 * The production implementation is provided by
 * [org.seuffert.librespeedy.di.NetworkModule] and performs
 * a real HTTP GET with short timeouts.
 */
fun interface Pinger {
    /**
     * Performs a single HTTP GET to [urlString] and returns the round-trip time
     * in milliseconds, or `null` if the request fails or times out.
     *
     * **This call is blocking** and must only be invoked from a thread/coroutine
     * context that allows blocking I/O (e.g. [kotlinx.coroutines.Dispatchers.IO]).
     */
    fun probe(urlString: String): Long?
}

