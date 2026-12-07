package dev.thinkami.d1jdbc.internal

import java.util.Properties

/**
 * Fully resolved connection settings.
 *
 * Once constructed, they are guaranteed to be well formed. Reachability and token validity are
 * separate matters, unknown until a request is actually sent.
 */
data class D1ConnectionSettings(
    val accountId: String,
    val databaseId: String,
    val apiToken: String,
    val baseUrl: String,
) {
    /** Shows only non-secret fields, to avoid leaking the token. */
    override fun toString(): String =
        "D1ConnectionSettings(accountId=" + accountId + ", databaseId=" + databaseId + ", baseUrl=" + baseUrl + ")"
}

class D1UrlException(message: String) : D1ClientException(message)

/**
 * Builds [D1ConnectionSettings] from a JDBC URL and connection properties.
 *
 * `java.net.URI` is not used: it would need re-parsing after stripping `jdbc:`, its allowed host
 * characters are implementation dependent, and useful error messages are hard to produce.
 * A pure conversion with no network access, so tests can cover it fully.
 */
object D1Url {

    const val PREFIX: String = "jdbc:cloudflare:d1:"

    private const val USER = "user"
    private const val PASSWORD = "password"
    private const val ACCOUNT_ID = "accountId"
    private const val API_TOKEN = "apiToken"
    private const val BASE_URL = "baseUrl"

    /** All recognized connection properties. Anything else is treated as a typo and rejected. */
    private val KNOWN_KEYS = linkedSetOf(USER, PASSWORD, ACCOUNT_ID, API_TOKEN, BASE_URL)

    /**
     * `java.util.UUID.fromString` also accepts inputs with loose digit counts, so match 8-4-4-4-12 explicitly.
     */
    private val UUID_FORMAT =
        Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")

    /**
     * Only decides whether [url] is meant for this driver, not whether it is well formed
     * (JDBC contract: accept our own invalid URL and let [parse] explain why).
     */
    fun accepts(url: String?): Boolean = url != null && url.startsWith(PREFIX, ignoreCase = true)

    /** Builds settings from our own [url] and [properties]. Throws [D1UrlException] if invalid. */
    fun parse(url: String, properties: Properties): D1ConnectionSettings {
        if (!accepts(url)) fail("Not a JDBC URL for this driver (it must start with " + PREFIX + ")")

        val databaseId = readDatabaseId(url.substring(PREFIX.length))
        val values = readProperties(properties)

        return D1ConnectionSettings(
            accountId = resolve(values, USER, ACCOUNT_ID, "account_id"),
            databaseId = databaseId,
            apiToken = resolve(values, PASSWORD, API_TOKEN, "API token"),
            baseUrl = readBaseUrl(values),
        )
    }

    private fun readDatabaseId(rest: String): String {
        if (!rest.startsWith("//")) {
            fail("The JDBC URL must have the form " + PREFIX + "//<database_id>")
        }
        var body = rest.substring(2)

        if (body.contains('#')) fail("The JDBC URL must not contain a fragment (#)")

        val question = body.indexOf('?')
        if (question >= 0) {
            failQuery(body.substring(question + 1))
        }

        if (body.contains('@')) {
            fail(
                "The JDBC URL must not contain user info (user:password@). " +
                    "Pass account_id in the " + USER + " property and the API token in the " + PASSWORD + " property",
            )
        }

        val slash = body.indexOf('/')
        val path = if (slash >= 0) body.substring(slash + 1) else ""
        if (slash >= 0) body = body.substring(0, slash)

        if (path.isNotEmpty()) fail("The JDBC URL has an unexpected path element: " + path)
        if (body.isEmpty()) fail("The JDBC URL has no database_id")
        if (!UUID_FORMAT.matches(body)) fail("database_id is not a UUID: " + body)

        return body
    }

    /** No query parameter is defined, so this always fails. */
    private fun failQuery(query: String): Nothing {
        val names = query.split('&').map { it.substringBefore('=') }.filter { it.isNotEmpty() }
        if (names.isEmpty()) fail("The JDBC URL must not contain a query string")

        // Settings that affect the destination or authentication are property-only, so a crafted URL cannot inject them.
        val propertyOnly = names.filter { it in KNOWN_KEYS }
        val hint = if (propertyOnly.isEmpty()) {
            ""
        } else {
            " (" + propertyOnly.joinToString(", ") + " can only be set as connection properties)"
        }
        fail("JDBC URL query parameters are not accepted: " + names.joinToString(", ") + hint)
    }

    private fun readProperties(properties: Properties): Map<String, String> {
        val values = LinkedHashMap<String, String>()
        val unknown = sortedSetOf<String>()
        val notString = sortedSetOf<String>()

        for (key in keysOf(properties)) {
            if (key !in KNOWN_KEYS) {
                unknown.add(key)
                continue
            }
            val value = properties.getProperty(key)
            // getProperty returns null for non-string values. Do not silently fall back to the default.
            if (value == null) notString.add(key) else values[key] = value
        }

        if (unknown.isNotEmpty()) {
            fail(
                "Unrecognized connection properties: " + unknown.joinToString(", ") +
                    " (allowed: " + KNOWN_KEYS.joinToString(", ") + ")",
            )
        }
        if (notString.isNotEmpty()) {
            fail("Connection property values are not strings: " + notString.joinToString(", "))
        }
        return values
    }

    /**
     * [Properties] can hold both keys from defaults and non-string values,
     * so collect from both sources to miss nothing.
     */
    private fun keysOf(properties: Properties): Set<String> {
        val keys = LinkedHashSet<String>()
        for (key in properties.keys) keys.add(key.toString())
        keys.addAll(properties.stringPropertyNames())
        return keys
    }

    /**
     * Reconciles the values of the standard key ([standardKey]) and the alias key ([aliasKey]).
     * A mismatch is rejected rather than resolved by precedence (so a stale token is never used silently).
     */
    private fun resolve(
        values: Map<String, String>,
        standardKey: String,
        aliasKey: String,
        label: String,
    ): String {
        val standard = values[standardKey]
        val alias = values[aliasKey]

        if (standard != null && alias != null && standard != alias) {
            fail(
                label + " differs between " + standardKey + " and " + aliasKey + ". " +
                    "Specify only one of them, or give both the same value",
            )
        }
        return standard
            ?: alias
            ?: fail(label + " is not specified (set the " + standardKey + " or " + aliasKey + " property)")
    }

    private fun readBaseUrl(values: Map<String, String>): String {
        val baseUrl = values[BASE_URL]?.trim() ?: return D1HttpClient.DEFAULT_BASE_URL
        if (baseUrl.isEmpty()) fail(BASE_URL + " is empty")
        return baseUrl
    }

    private fun fail(reason: String): Nothing = throw D1UrlException(reason)
}
