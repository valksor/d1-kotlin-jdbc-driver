package dev.thinkami.d1jdbc.internal

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import java.util.Properties

private const val DATABASE_ID = "3f1a2b4c-5d6e-4f70-8a91-b2c3d4e5f607"
private const val ACCOUNT_ID = "11111111111111111111111111111111"
private const val API_TOKEN = "test-api-token-must-not-leak"
private const val URL = "jdbc:cloudflare:d1://$DATABASE_ID"

private fun props(vararg pairs: Pair<String, String>): Properties =
    Properties().apply { for ((key, value) in pairs) setProperty(key, value) }

private fun credentials(): Properties = props("user" to ACCOUNT_ID, "password" to API_TOKEN)

class D1UrlTest : FunSpec({

    context("recognizing this driver's URL") {
        test("accepts its own URL") {
            D1Url.accepts(URL) shouldBe true
        }

        test("subprotocol matching is case-insensitive") {
            D1Url.accepts("JDBC:CLOUDFLARE:D1://$DATABASE_ID") shouldBe true
        }

        test("does not accept another driver's URL") {
            D1Url.accepts("jdbc:postgresql://localhost/db") shouldBe false
            D1Url.accepts("jdbc:sqlite:/tmp/a.db") shouldBe false
            D1Url.accepts("jdbc:cloudflare:d2://$DATABASE_ID") shouldBe false
        }

        test("does not accept null") {
            D1Url.accepts(null) shouldBe false
        }

        test("recognizing its own URL ignores format validity") {
            // An invalid URL that is ours is accepted, and parsing explains why with an exception.
            D1Url.accepts("jdbc:cloudflare:d1://not-a-uuid") shouldBe true
        }
    }

    context("extracting and validating database_id") {
        test("extracts the UUID as database_id") {
            D1Url.parse(URL, credentials()).databaseId shouldBe DATABASE_ID
        }

        test("only a trailing slash is allowed") {
            D1Url.parse("$URL/", credentials()).databaseId shouldBe DATABASE_ID
        }

        test("rejects a non-UUID database_id") {
            val ex = shouldThrow<D1UrlException> {
                D1Url.parse("jdbc:cloudflare:d1://not-a-uuid", credentials())
            }
            ex.message!! shouldContain "not-a-uuid"
        }

        test("rejects a UUID with too few digits") {
            shouldThrow<D1UrlException> {
                D1Url.parse("jdbc:cloudflare:d1://3f1a2b4c-5d6e-4f70-8a91-b2c3d4e5f60", credentials())
            }
        }

        test("rejects a UUID with non-hex characters") {
            shouldThrow<D1UrlException> {
                D1Url.parse("jdbc:cloudflare:d1://3f1a2b4c-5d6e-4f70-8a91-b2c3d4e5f60z", credentials())
            }
        }

        test("rejects an empty database_id") {
            val ex = shouldThrow<D1UrlException> { D1Url.parse("jdbc:cloudflare:d1://", credentials()) }
            ex.message!! shouldContain "database_id"
        }

        test("rejects unexpected path elements") {
            val ex = shouldThrow<D1UrlException> { D1Url.parse("$URL/extra", credentials()) }
            ex.message!! shouldContain "extra"
        }

        test("rejects a URL whose host part does not start with //") {
            shouldThrow<D1UrlException> { D1Url.parse("jdbc:cloudflare:d1:$DATABASE_ID", credentials()) }
        }

        test("rejects a URL with user info without leaking the value") {
            val ex = shouldThrow<D1UrlException> {
                D1Url.parse("jdbc:cloudflare:d1://$ACCOUNT_ID:$API_TOKEN@$DATABASE_ID", credentials())
            }
            ex.message!! shouldNotContain API_TOKEN
        }
    }

    context("rejecting query parameters") {
        test("rejects an unknown query parameter and names it") {
            val ex = shouldThrow<D1UrlException> { D1Url.parse("$URL?retries=5", credentials()) }
            ex.message!! shouldContain "retries"
        }

        test("baseUrl cannot be set in the URL query") {
            val ex = shouldThrow<D1UrlException> {
                D1Url.parse("$URL?baseUrl=https://evil.example", credentials())
            }
            ex.message!! shouldContain "baseUrl"
        }

        test("rejects a URL with a fragment") {
            shouldThrow<D1UrlException> { D1Url.parse("$URL#frag", credentials()) }
        }

        test("rejects an empty query string too") {
            shouldThrow<D1UrlException> { D1Url.parse("$URL?", credentials()) }
        }
    }

    context("resolving credentials") {
        test("resolves with user / password") {
            val settings = D1Url.parse(URL, credentials())
            settings.accountId shouldBe ACCOUNT_ID
            settings.apiToken shouldBe API_TOKEN
        }

        test("resolves with accountId / apiToken") {
            val settings = D1Url.parse(URL, props("accountId" to ACCOUNT_ID, "apiToken" to API_TOKEN))
            settings.accountId shouldBe ACCOUNT_ID
            settings.apiToken shouldBe API_TOKEN
        }

        test("accepts matching values from both routes") {
            val settings = D1Url.parse(
                URL,
                props(
                    "user" to ACCOUNT_ID,
                    "accountId" to ACCOUNT_ID,
                    "password" to API_TOKEN,
                    "apiToken" to API_TOKEN,
                ),
            )
            settings.accountId shouldBe ACCOUNT_ID
            settings.apiToken shouldBe API_TOKEN
        }

        test("rejects conflicting account_id from the two routes") {
            val ex = shouldThrow<D1UrlException> {
                D1Url.parse(URL, props("user" to ACCOUNT_ID, "accountId" to "99999", "password" to API_TOKEN))
            }
            ex.message!! shouldContain "user"
            ex.message!! shouldContain "accountId"
        }

        test("rejects conflicting API tokens without leaking the values") {
            val ex = shouldThrow<D1UrlException> {
                D1Url.parse(URL, props("user" to ACCOUNT_ID, "password" to API_TOKEN, "apiToken" to "other"))
            }
            ex.message!! shouldContain "password"
            ex.message!! shouldContain "apiToken"
            ex.message!! shouldNotContain API_TOKEN
        }

        test("rejects a missing API token") {
            val ex = shouldThrow<D1UrlException> { D1Url.parse(URL, props("user" to ACCOUNT_ID)) }
            ex.message!! shouldContain "password"
        }

        test("rejects a missing account_id") {
            val ex = shouldThrow<D1UrlException> { D1Url.parse(URL, props("password" to API_TOKEN)) }
            ex.message!! shouldContain "user"
        }

        test("empty properties are rejected as a missing account_id") {
            shouldThrow<D1UrlException> { D1Url.parse(URL, Properties()) }
        }
    }

    context("resolving baseUrl") {
        test("the default is the Cloudflare API endpoint") {
            D1Url.parse(URL, credentials()).baseUrl shouldBe D1HttpClient.DEFAULT_BASE_URL
        }

        test("can be overridden with a property") {
            val properties = credentials().apply { setProperty("baseUrl", "http://localhost:8080") }
            D1Url.parse(URL, properties).baseUrl shouldBe "http://localhost:8080"
        }

        test("rejects an empty baseUrl") {
            val properties = credentials().apply { setProperty("baseUrl", "  ") }
            shouldThrow<D1UrlException> { D1Url.parse(URL, properties) }
        }
    }

    context("rejecting unknown connection properties") {
        test("rejects a misspelled key and names it") {
            val properties = credentials().apply { setProperty("baseURL", "http://localhost:8080") }
            val ex = shouldThrow<D1UrlException> { D1Url.parse(URL, properties) }
            ex.message!! shouldContain "baseURL"
        }

        test("reports all unknown keys") {
            val properties = credentials().apply {
                setProperty("retries", "5")
                setProperty("timeout", "10")
            }
            val ex = shouldThrow<D1UrlException> { D1Url.parse(URL, properties) }
            ex.message!! shouldContain "retries"
            ex.message!! shouldContain "timeout"
        }

        test("rejects a non-string property value instead of ignoring it") {
            val properties = credentials().apply { put("baseUrl", 42) }
            val ex = shouldThrow<D1UrlException> { D1Url.parse(URL, properties) }
            ex.message!! shouldContain "baseUrl"
        }
    }
})
