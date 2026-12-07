package dev.thinkami.d1jdbc

import dev.thinkami.d1jdbc.internal.D1Exceptions
import dev.thinkami.d1jdbc.internal.D1HttpClient
import dev.thinkami.d1jdbc.internal.D1Url
import dev.thinkami.d1jdbc.internal.D1UrlException
import java.sql.Connection
import java.sql.Driver
import java.sql.DriverManager
import java.sql.DriverPropertyInfo
import java.util.Properties
import java.util.logging.Logger

/**
 * Entry point of the JDBC driver for Cloudflare D1.
 *
 * Discovery uses ServiceLoader via `META-INF/services/java.sql.Driver`; registration calls
 * [DriverManager.registerDriver] from the static initializer. The two are halves of one mechanism:
 * without either, `DriverManager` cannot find the driver (see the note in the companion object).
 * ServiceLoader instantiates without arguments, so keep the public default constructor.
 */
class D1Driver : Driver {

    override fun acceptsURL(url: String?): Boolean = D1Url.accepts(url)

    /**
     * Returns null, without throwing, for URLs meant for another driver (JDBC contract).
     * For its own URLs it validates the format and explains errors with SQLException.
     */
    override fun connect(url: String?, info: Properties?): Connection? {
        if (!D1Url.accepts(url)) return null

        val settings = try {
            D1Url.parse(url!!, info ?: Properties())
        } catch (e: D1UrlException) {
            throw D1Exceptions.of(e)
        }

        // No network access here. isValid and query execution check reachability.
        return D1Connection(
            settings,
            D1HttpClient(
                accountId = settings.accountId,
                databaseId = settings.databaseId,
                apiToken = settings.apiToken,
                baseUrl = settings.baseUrl,
            ),
        )
    }

    override fun getMajorVersion(): Int = MAJOR_VERSION

    override fun getMinorVersion(): Int = MINOR_VERSION

    /** false because the full JDBC 4.3 compliance tests have not been run (self-report required by JDBC). */
    override fun jdbcCompliant(): Boolean = false

    override fun getParentLogger(): Logger = throw D1Exceptions.unsupported("java.sql.Driver", "getParentLogger")

    /**
     * Tells the IDE connection dialog what can be specified.
     * The token has no default value, so it does not remain in the UI or logs.
     */
    override fun getPropertyInfo(url: String?, info: Properties?): Array<DriverPropertyInfo> {
        val given = info ?: Properties()
        return arrayOf(
            property("user", given, "Cloudflare account_id", required = true),
            property("password", given, "Cloudflare API token", required = true, secret = true),
            property("accountId", given, "account_id (same as user; if both are given they must match)"),
            property("apiToken", given, "API token (same as password; if both are given they must match)", secret = true),
            property("baseUrl", given, "Base URL to connect to (default: " + D1HttpClient.DEFAULT_BASE_URL + ")"),
        )
    }

    private fun property(
        name: String,
        given: Properties,
        description: String,
        required: Boolean = false,
        secret: Boolean = false,
    ): DriverPropertyInfo =
        DriverPropertyInfo(name, if (secret) null else given.getProperty(name)).apply {
            this.description = description
            this.required = required
        }

    internal companion object {

        // The driver name and version must equal what DatabaseMetaData reports,
        // so both refer to these (change C design.md D6).
        // Until release, bump within 0.0.x for each verification build (PLAN.md §1, versioning).
        // Raise to 0.1.0 only when the user decides to release.
        const val MAJOR_VERSION = 0
        const val MINOR_VERSION = 0
        const val PATCH_VERSION = 3
        const val VERSION = "" + MAJOR_VERSION + "." + MINOR_VERSION + "." + PATCH_VERSION

        init {
            // ServiceLoader only loads and instantiates this class; it does not register it with
            // DriverManager (see DriverManager.ensureDriversInitialized in the JDK). Registration happens here.
            // The point of using ServiceLoader too is that users need no Class.forName,
            // and this initializer is not a hack but one half of the JDBC 4.0+ registration mechanism.
            DriverManager.registerDriver(D1Driver())
        }
    }
}
