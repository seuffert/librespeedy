package org.seuffert.librespeedy

/**
 * Abstraction over DNS hostname resolution, injected into [PublicServerListLoader].
 *
 * Keeping this as a `fun interface` makes it trivial to replace with a fake in
 * unit tests without spinning up a real network.
 *
 * The production implementation is provided by
 * [org.seuffert.librespeedy.di.NetworkModule] and delegates
 * to [java.net.InetAddress].
 */
fun interface DnsResolver {
    /**
     * Attempts to resolve [hostname] to at least one IP address.
     *
     * **This call is blocking** and must only be invoked from a thread/coroutine
     * context that allows blocking I/O (e.g. [kotlinx.coroutines.Dispatchers.IO]).
     *
     * @return `true` if one or more addresses were resolved successfully,
     *   `false` on any failure (NXDOMAIN, network error, timeout, …).
     */
    fun lookup(hostname: String): Boolean
}

