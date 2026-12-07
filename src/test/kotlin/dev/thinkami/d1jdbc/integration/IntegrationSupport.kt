package dev.thinkami.d1jdbc.integration

import io.kotest.core.annotation.Condition
import io.kotest.core.spec.Spec
import java.sql.Connection
import java.sql.DriverManager
import java.util.Properties
import java.util.concurrent.atomic.AtomicInteger
import kotlin.reflect.KClass

/**
 * Base for integration tests that connect to a real D1.
 *
 * Credentials come only from environment variables and are never put in logs, exception messages, or assertions.
 * Without them (development machines, CI) [RequiresD1] disables the specs entirely,
 * so `./gradlew test` always stays green.
 */
object D1TestEnvironment {

    const val ACCOUNT_ID_VAR = "CLOUDFLARE_ACCOUNT_ID"
    const val API_TOKEN_VAR = "CLOUDFLARE_API_TOKEN"
    const val DATABASE_ID_VAR = "CLOUDFLARE_D1_DATABASE_ID"

    /** Whether integration tests can run here, gated on the presence of the token (PLAN.md §6-3). */
    fun isAvailable(): Boolean = listOf(ACCOUNT_ID_VAR, API_TOKEN_VAR, DATABASE_ID_VAR)
        .all { !System.getenv(it).isNullOrBlank() }

    fun url(): String = "jdbc:cloudflare:d1://" + require(DATABASE_ID_VAR)

    fun connect(): Connection {
        val properties = Properties().apply {
            setProperty("user", require(ACCOUNT_ID_VAR))
            setProperty("password", require(API_TOKEN_VAR))
        }
        return DriverManager.getConnection(url(), properties)
    }

    fun connectWithBadToken(): Connection {
        val properties = Properties().apply {
            setProperty("user", require(ACCOUNT_ID_VAR))
            setProperty("password", "definitely-not-a-valid-token")
        }
        return DriverManager.getConnection(url(), properties)
    }

    /**
     * Builds a table name that tolerates collisions and leftovers.
     * The `it_` prefix marks tables so that missed teardowns can be cleaned up later (PLAN.md §6).
     */
    fun tableName(label: String): String =
        "it_" + label + "_" + java.lang.Long.toString(runId, 36) + "_" + counter.incrementAndGet()

    /** Never returns the value in messages; if missing, fails naming only the variable. */
    private fun require(name: String): String =
        System.getenv(name)?.takeIf { it.isNotBlank() }
            ?: error("Environment variable " + name + " is not set")

    /** Identifier that changes per run, so names do not collide with parallel runs or leftovers. */
    private val runId: Long = System.nanoTime()

    private val counter = AtomicInteger()
}

/** Enables specs only when the connection environment variables are all present. */
class RequiresD1 : Condition {
    override fun evaluate(kclass: KClass<out Spec>): Boolean = D1TestEnvironment.isAvailable()
}
