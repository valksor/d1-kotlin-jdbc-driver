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

    context("自ドライバー宛 URL の判定") {
        test("自分宛の URL を受理する") {
            D1Url.accepts(URL) shouldBe true
        }

        test("サブプロトコルの照合は大文字小文字を区別しない") {
            D1Url.accepts("JDBC:CLOUDFLARE:D1://$DATABASE_ID") shouldBe true
        }

        test("他ドライバー宛の URL は受理しない") {
            D1Url.accepts("jdbc:postgresql://localhost/db") shouldBe false
            D1Url.accepts("jdbc:sqlite:/tmp/a.db") shouldBe false
            D1Url.accepts("jdbc:cloudflare:d2://$DATABASE_ID") shouldBe false
        }

        test("null は受理しない") {
            D1Url.accepts(null) shouldBe false
        }

        test("自分宛かどうかの判定は形式の正しさを見ない") {
            // 不正な URL でも「自分宛」なら受理し、パース時に例外で理由を伝える。
            D1Url.accepts("jdbc:cloudflare:d1://not-a-uuid") shouldBe true
        }
    }

    context("database_id の取り出しと検証") {
        test("UUID を database_id として取り出す") {
            D1Url.parse(URL, credentials()).databaseId shouldBe DATABASE_ID
        }

        test("末尾のスラッシュのみは許容する") {
            D1Url.parse("$URL/", credentials()).databaseId shouldBe DATABASE_ID
        }

        test("UUID でない database_id は拒否する") {
            val ex = shouldThrow<D1UrlException> {
                D1Url.parse("jdbc:cloudflare:d1://not-a-uuid", credentials())
            }
            ex.message!! shouldContain "not-a-uuid"
        }

        test("桁数の足りない UUID は拒否する") {
            shouldThrow<D1UrlException> {
                D1Url.parse("jdbc:cloudflare:d1://3f1a2b4c-5d6e-4f70-8a91-b2c3d4e5f60", credentials())
            }
        }

        test("16 進以外の文字を含む UUID は拒否する") {
            shouldThrow<D1UrlException> {
                D1Url.parse("jdbc:cloudflare:d1://3f1a2b4c-5d6e-4f70-8a91-b2c3d4e5f60z", credentials())
            }
        }

        test("database_id が空なら拒否する") {
            val ex = shouldThrow<D1UrlException> { D1Url.parse("jdbc:cloudflare:d1://", credentials()) }
            ex.message!! shouldContain "database_id"
        }

        test("想定外のパス要素は拒否する") {
            val ex = shouldThrow<D1UrlException> { D1Url.parse("$URL/extra", credentials()) }
            ex.message!! shouldContain "extra"
        }

        test("ホスト部が // で始まらない URL は拒否する") {
            shouldThrow<D1UrlException> { D1Url.parse("jdbc:cloudflare:d1:$DATABASE_ID", credentials()) }
        }

        test("ユーザー情報部付きの URL は拒否し、値を漏らさない") {
            val ex = shouldThrow<D1UrlException> {
                D1Url.parse("jdbc:cloudflare:d1://$ACCOUNT_ID:$API_TOKEN@$DATABASE_ID", credentials())
            }
            ex.message!! shouldNotContain API_TOKEN
        }
    }

    context("クエリパラメータの拒否") {
        test("未知のクエリパラメータはパラメータ名を示して拒否する") {
            val ex = shouldThrow<D1UrlException> { D1Url.parse("$URL?retries=5", credentials()) }
            ex.message!! shouldContain "retries"
        }

        test("baseUrl は URL クエリでは指定できない") {
            val ex = shouldThrow<D1UrlException> {
                D1Url.parse("$URL?baseUrl=https://evil.example", credentials())
            }
            ex.message!! shouldContain "baseUrl"
        }

        test("フラグメント付きの URL は拒否する") {
            shouldThrow<D1UrlException> { D1Url.parse("$URL#frag", credentials()) }
        }

        test("空のクエリ文字列も拒否する") {
            shouldThrow<D1UrlException> { D1Url.parse("$URL?", credentials()) }
        }
    }

    context("認証情報の解決") {
        test("user / password で解決する") {
            val settings = D1Url.parse(URL, credentials())
            settings.accountId shouldBe ACCOUNT_ID
            settings.apiToken shouldBe API_TOKEN
        }

        test("accountId / apiToken で解決する") {
            val settings = D1Url.parse(URL, props("accountId" to ACCOUNT_ID, "apiToken" to API_TOKEN))
            settings.accountId shouldBe ACCOUNT_ID
            settings.apiToken shouldBe API_TOKEN
        }

        test("両経路の値が一致していれば受理する") {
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

        test("account_id が両経路で矛盾したら拒否する") {
            val ex = shouldThrow<D1UrlException> {
                D1Url.parse(URL, props("user" to ACCOUNT_ID, "accountId" to "99999", "password" to API_TOKEN))
            }
            ex.message!! shouldContain "user"
            ex.message!! shouldContain "accountId"
        }

        test("API トークンが両経路で矛盾したら拒否し、値を漏らさない") {
            val ex = shouldThrow<D1UrlException> {
                D1Url.parse(URL, props("user" to ACCOUNT_ID, "password" to API_TOKEN, "apiToken" to "other"))
            }
            ex.message!! shouldContain "password"
            ex.message!! shouldContain "apiToken"
            ex.message!! shouldNotContain API_TOKEN
        }

        test("API トークンが無ければ拒否する") {
            val ex = shouldThrow<D1UrlException> { D1Url.parse(URL, props("user" to ACCOUNT_ID)) }
            ex.message!! shouldContain "password"
        }

        test("account_id が無ければ拒否する") {
            val ex = shouldThrow<D1UrlException> { D1Url.parse(URL, props("password" to API_TOKEN)) }
            ex.message!! shouldContain "user"
        }

        test("プロパティが空なら account_id の不足として拒否する") {
            shouldThrow<D1UrlException> { D1Url.parse(URL, Properties()) }
        }
    }

    context("baseUrl の解決") {
        test("既定値は Cloudflare の API エンドポイント") {
            D1Url.parse(URL, credentials()).baseUrl shouldBe D1HttpClient.DEFAULT_BASE_URL
        }

        test("プロパティで上書きできる") {
            val properties = credentials().apply { setProperty("baseUrl", "http://localhost:8080") }
            D1Url.parse(URL, properties).baseUrl shouldBe "http://localhost:8080"
        }

        test("空の baseUrl は拒否する") {
            val properties = credentials().apply { setProperty("baseUrl", "  ") }
            shouldThrow<D1UrlException> { D1Url.parse(URL, properties) }
        }
    }

    context("未知の接続プロパティの拒否") {
        test("綴り違いのキーはキー名を示して拒否する") {
            val properties = credentials().apply { setProperty("baseURL", "http://localhost:8080") }
            val ex = shouldThrow<D1UrlException> { D1Url.parse(URL, properties) }
            ex.message!! shouldContain "baseURL"
        }

        test("複数の未知キーはすべて報告する") {
            val properties = credentials().apply {
                setProperty("retries", "5")
                setProperty("timeout", "10")
            }
            val ex = shouldThrow<D1UrlException> { D1Url.parse(URL, properties) }
            ex.message!! shouldContain "retries"
            ex.message!! shouldContain "timeout"
        }

        test("値が文字列でないプロパティは黙って無視せず拒否する") {
            val properties = credentials().apply { put("baseUrl", 42) }
            val ex = shouldThrow<D1UrlException> { D1Url.parse(URL, properties) }
            ex.message!! shouldContain "baseUrl"
        }
    }
})
