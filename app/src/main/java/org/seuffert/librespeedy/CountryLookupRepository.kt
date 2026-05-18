package org.seuffert.librespeedy

import android.content.Context
import android.util.Log
import com.maxmind.db.Reader
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.InetAddress
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Resolves ISO 3166-1 alpha-2 country codes from IP addresses using the
 * bundled DB-IP Country Lite database (`assets/dbip-country.mmdb`).
 *
 * The database is opened lazily on the first call to [lookupCountry] and kept
 * in memory for the lifetime of the application process.  All operations are
 * safe to call from any thread — [com.maxmind.db.Reader] is documented as
 * thread-safe for concurrent reads once opened.
 *
 * **Attribution (CC BY 4.0 requirement):**
 * IP geolocation data is provided by [DB-IP](https://db-ip.com), licensed
 * under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).
 *
 * @see PublicServerListLoader
 */
@Singleton
class CountryLookupRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private companion object {
        private const val TAG = "LSP-CountryLookup"
        private const val DB_ASSET_PATH = "dbip-country.mmdb"
    }

    /**
     * Thread-safe MMDB reader; `null` if the asset could not be opened or is
     * corrupt (in which case every lookup returns `null` gracefully).
     */
    private val reader: Reader? by lazy {
        try {
            context.assets.open(DB_ASSET_PATH).use { stream ->
                Reader(stream)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open DB-IP database from assets: ${e.message}", e)
            null
        }
    }

    /**
     * Returns the ISO 3166-1 alpha-2 country code for [ip] (e.g. `"DE"`, `"US"`),
     * or `null` if [ip] is blank, not parseable as an IP address, or not found in
     * the database (private/reserved ranges, newly allocated prefixes, etc.).
     *
     * Exceptions from the underlying MMDB reader are silently swallowed so that
     * a lookup failure never crashes the server-list loading pipeline.
     */
    fun lookupCountry(ip: String?): String? {
        if (ip.isNullOrBlank()) return null
        return try {
            val inet = InetAddress.getByName(ip)
            @Suppress("UNCHECKED_CAST")
            val record = reader?.get(inet, Map::class.java) as? Map<String, Any?>
            (record?.get("country") as? Map<*, *>)?.get("iso_code") as? String
        } catch (e: Exception) {
            Log.w(TAG, "Country lookup failed for $ip: ${e.message}")
            null
        }
    }
}


