package dev.thinkami.d1jdbc.internal

import java.util.Properties

/**
 * 接続に必要な設定が確定した状態。
 *
 * 生成できた時点で「形式としては正しい」ことが保証される。到達性とトークンの正当性は別問題で、
 * 実際にリクエストを送るまで分からない。
 */
data class D1ConnectionSettings(
    val accountId: String,
    val databaseId: String,
    val apiToken: String,
    val baseUrl: String,
) {
    /** トークンを漏らさないよう、秘密でない項目だけを示す。 */
    override fun toString(): String =
        "D1ConnectionSettings(accountId=" + accountId + ", databaseId=" + databaseId + ", baseUrl=" + baseUrl + ")"
}

/** JDBC URL または接続プロパティを受け入れられなかった。 */
class D1UrlException(message: String) : D1ClientException(message)

/**
 * JDBC URL と接続プロパティから [D1ConnectionSettings] を組み立てる。
 *
 * `java.net.URI` に委ねないのは、`jdbc:` を剥がして再パースする二度手間になるうえ、
 * ホスト名として許す文字が実装依存で、利用者に伝わるエラーメッセージを作りにくいため。
 * ネットワークには一切触れない純粋な変換なので、テストで網羅できる。
 */
object D1Url {

    /** 自ドライバー宛を示すサブプロトコル。 */
    const val PREFIX: String = "jdbc:cloudflare:d1:"

    private const val USER = "user"
    private const val PASSWORD = "password"
    private const val ACCOUNT_ID = "accountId"
    private const val API_TOKEN = "apiToken"
    private const val BASE_URL = "baseUrl"

    /** 認識する接続プロパティの全量。これ以外はタイポとみなして拒否する。 */
    private val KNOWN_KEYS = linkedSetOf(USER, PASSWORD, ACCOUNT_ID, API_TOKEN, BASE_URL)

    /**
     * `java.util.UUID.fromString` は桁数の緩い入力も受理してしまうため、8-4-4-4-12 を明示的に照合する。
     */
    private val UUID_FORMAT =
        Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")

    /**
     * [url] が自ドライバー宛かどうかだけを判定する。形式の正しさは見ない
     * （不正な自分宛 URL は「受理したうえで [parse] が理由を説明する」のが JDBC の契約）。
     */
    fun accepts(url: String?): Boolean = url != null && url.startsWith(PREFIX, ignoreCase = true)

    /** 自分宛の [url] と [properties] から接続設定を組み立てる。不正なら [D1UrlException]。 */
    fun parse(url: String, properties: Properties): D1ConnectionSettings {
        if (!accepts(url)) fail("このドライバー宛の JDBC URL ではありません（" + PREFIX + " で始まる必要があります）")

        val databaseId = readDatabaseId(url.substring(PREFIX.length))
        val values = readProperties(properties)

        return D1ConnectionSettings(
            accountId = resolve(values, USER, ACCOUNT_ID, "account_id"),
            databaseId = databaseId,
            apiToken = resolve(values, PASSWORD, API_TOKEN, "API トークン"),
            baseUrl = readBaseUrl(values),
        )
    }

    private fun readDatabaseId(rest: String): String {
        if (!rest.startsWith("//")) {
            fail("JDBC URL は " + PREFIX + "//<database_id> の形式でなければなりません")
        }
        var body = rest.substring(2)

        if (body.contains('#')) fail("JDBC URL にフラグメント（#）は指定できません")

        val question = body.indexOf('?')
        if (question >= 0) {
            failQuery(body.substring(question + 1))
        }

        if (body.contains('@')) {
            fail(
                "JDBC URL にユーザー情報部（user:password@）は指定できません。" +
                    "account_id は " + USER + "、API トークンは " + PASSWORD + " プロパティで渡してください",
            )
        }

        val slash = body.indexOf('/')
        val path = if (slash >= 0) body.substring(slash + 1) else ""
        if (slash >= 0) body = body.substring(0, slash)

        if (path.isNotEmpty()) fail("JDBC URL に想定外のパス要素があります: " + path)
        if (body.isEmpty()) fail("JDBC URL に database_id が指定されていません")
        if (!UUID_FORMAT.matches(body)) fail("database_id が UUID 形式ではありません: " + body)

        return body
    }

    /** クエリパラメータは 1 つも定義していないため、常に失敗する。 */
    private fun failQuery(query: String): Nothing {
        val names = query.split('&').map { it.substringBefore('=') }.filter { it.isNotEmpty() }
        if (names.isEmpty()) fail("JDBC URL にクエリ文字列は指定できません")

        // 送信先や認証に影響する設定を細工 URL から注入されないよう、接続プロパティ限定にしている。
        val propertyOnly = names.filter { it in KNOWN_KEYS }
        val hint = if (propertyOnly.isEmpty()) {
            ""
        } else {
            "（" + propertyOnly.joinToString(", ") + " は接続プロパティでのみ指定できます）"
        }
        fail("JDBC URL のクエリパラメータは受け付けません: " + names.joinToString(", ") + hint)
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
            // getProperty は値が文字列でなければ null を返す。黙って既定値に落とさない。
            if (value == null) notString.add(key) else values[key] = value
        }

        if (unknown.isNotEmpty()) {
            fail(
                "認識できない接続プロパティです: " + unknown.joinToString(", ") +
                    "（指定できるのは " + KNOWN_KEYS.joinToString(", ") + "）",
            )
        }
        if (notString.isNotEmpty()) {
            fail("接続プロパティの値が文字列ではありません: " + notString.joinToString(", "))
        }
        return values
    }

    /**
     * [Properties] は defaults 経由のキーと文字列でない値の両方を取りうるため、
     * 2 系統から集めて取りこぼしを防ぐ。
     */
    private fun keysOf(properties: Properties): Set<String> {
        val keys = LinkedHashSet<String>()
        for (key in properties.keys) keys.add(key.toString())
        keys.addAll(properties.stringPropertyNames())
        return keys
    }

    /**
     * 標準キー（[standardKey]）と別名キー（[aliasKey]）の値を突き合わせる。
     * 食い違いは優先順位で黙って解決せず拒否する（古いトークンが黙って使われる事故を防ぐ）。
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
                label + " が " + standardKey + " と " + aliasKey + " で食い違っています。" +
                    "どちらか一方だけを指定するか、同じ値にしてください",
            )
        }
        return standard
            ?: alias
            ?: fail(label + " が指定されていません（" + standardKey + " または " + aliasKey + " プロパティで指定してください）")
    }

    private fun readBaseUrl(values: Map<String, String>): String {
        val baseUrl = values[BASE_URL]?.trim() ?: return D1HttpClient.DEFAULT_BASE_URL
        if (baseUrl.isEmpty()) fail(BASE_URL + " が空です")
        return baseUrl
    }

    private fun fail(reason: String): Nothing = throw D1UrlException(reason)
}
