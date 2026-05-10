@file:Suppress("unused") // DnsResolver and its SAM method are used via Hilt injection
                         // and implicit SAM conversion; the IDE can't trace either.
package org.seuffert.librespeedy

import java.net.InetAddress

/**
 * Abstraction over DNS hostname resolution, injected into [PublicServerListLoader].
 *
 * Keeping this as a `fun interface` makes it trivial to replace with a fake in
 * unit tests without spinning up a real network.
 *
 * The production implementation is provided by
 * [org.seuffert.librespeedy.di.NetworkModule] and delegates to
 * [InetAddress.getAllByName].
 *
 * The return type was changed from `Boolean` to `List<InetAddress>?` so that
 * [PublicServerListLoader.filterByDns] can capture the first resolved address and
 * store it in [ResolvedServerBackend.resolvedIp].  That IP will be fed into the
 * MaxMind GeoLite2 database in a future iteration to derive country codes.
 */
fun interface DnsResolver {
    /**
     * Attempts to resolve [hostname] to at least one IP address.
     *
     * **This call is blocking** and must only be invoked from a thread/coroutine
     * context that allows blocking I/O (e.g. [kotlinx.coroutines.Dispatchers.IO]).
     *
     * @return A non-empty list of resolved [InetAddress] objects on success, or
     *   `null` (and also treated as failure if the list is empty) when resolution
     *   fails for any reason (NXDOMAIN, network error, timeout, …).
     */
    @Suppress("unused") // called through the injected instance in PublicServerListLoader
    fun lookup(hostname: String): List<InetAddress>?
}
