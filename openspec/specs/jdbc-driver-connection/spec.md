# jdbc-driver-connection スペック

## Purpose

JDBC ドライバーの入口 — JDBC URL の受理・パース・検証、接続情報（account_id / API トークン /
接続先ベース URL）の解決規則、ドライバー登録の方法、および接続オブジェクトの
ライフサイクルと有効性確認の挙動を定義する。

## Requirements

### Requirement: ドライバーの登録と発見

利用者は明示的なクラスロード（`Class.forName`）なしに本ドライバーを使えなければならない
（MUST）。そのためドライバーは、配布物に含む `META-INF/services/java.sql.Driver` によって
ServiceLoader から発見・生成され、かつ自身のクラス初期化時に
`DriverManager.registerDriver` によって登録されなければならない（MUST）。

この 2 つは同じ登録機構の両輪である。`DriverManager` は ServiceLoader で見つけた
ドライバーを生成するだけで登録は行わないため、いずれか一方だけでは
`DriverManager` から発見されない。ドライバー実装クラスは公開（public）かつ
引数なしで生成可能でなければならない（MUST）。同じクラスが複数回登録されては
ならない（MUST NOT）。

#### Scenario: DriverManager 経由の取得

- **WHEN** ドライバーを classpath に置き、`DriverManager.getDriver("jdbc:cloudflare:d1://<UUID>")` を呼ぶ
- **THEN** 明示的なクラスロードなしに本ドライバーが返る

#### Scenario: DriverManager 経由の接続

- **WHEN** `DriverManager.getConnection(url, account_id, APIトークン)` を呼ぶ
- **THEN** 明示的なクラスロードなしに接続が得られる

#### Scenario: 重複登録の防止

- **WHEN** ドライバーが読み込まれた状態で `DriverManager.getDrivers()` を列挙する
- **THEN** 本ドライバーの登録は 1 件だけである

### Requirement: 自ドライバー宛 URL の判定

ドライバーは URL が `jdbc:cloudflare:d1:` で始まる場合にのみ、自分宛の URL として
受理しなければならない（MUST）。それ以外の URL に対しては受理判定を false とし、
接続要求に対しては例外を投げずに「接続なし」を返さなければならない（MUST）
（JDBC の契約。PLAN.md §4-6）。URL が null の場合は受理判定を false としなければ
ならない（MUST）。サブプロトコルの照合は大文字小文字を区別しない（MUST）。

#### Scenario: 他ドライバー宛の URL

- **WHEN** `jdbc:postgresql://localhost/db` で受理判定と接続要求を行う
- **THEN** 受理判定は false を返し、接続要求は例外を投げずに接続なし（null）を返す

#### Scenario: 自分宛の URL

- **WHEN** `jdbc:cloudflare:d1://<正しい UUID>` で受理判定を行う
- **THEN** 受理判定は true を返す

#### Scenario: 大文字小文字の違い

- **WHEN** `JDBC:CLOUDFLARE:D1://<正しい UUID>` で受理判定を行う
- **THEN** 受理判定は true を返す

### Requirement: URL からの database_id の取り出しと検証

URL のホスト部（`jdbc:cloudflare:d1://` の直後）は database_id でなければならず（MUST）、
ドライバーは接続時にそれが UUID 形式であることを検証しなければならない（MUST）。
account_id を URL に含める形式は受理してはならない（MUST NOT）。database_id が
空、または UUID 形式でない場合は、接続時に URL 形式の誤りと分かる例外を投げなければ
ならない（MUST）（PLAN.md §4-2・§4-6）。URL 末尾のスラッシュのみのパス
（`jdbc:cloudflare:d1://<UUID>/`）は許容してよいが、それ以外のパス要素は
エラーとしなければならない（MUST）。API トークンを URL に含める形式を
提供してはならない（MUST NOT）（PLAN.md §4-3）。

#### Scenario: 正しい database_id

- **WHEN** `jdbc:cloudflare:d1://3f1a2b4c-5d6e-4f70-8a91-b2c3d4e5f607` で接続する
- **THEN** その値が database_id として使われ、URL 形式に関する例外は発生しない

#### Scenario: UUID でない database_id

- **WHEN** `jdbc:cloudflare:d1://not-a-uuid` で接続する
- **THEN** 接続は失敗し、URL 形式の誤りであることが分かる例外が投げられる（ネットワーク送信は行われない）

#### Scenario: database_id が空

- **WHEN** `jdbc:cloudflare:d1://` で接続する
- **THEN** 接続は失敗し、database_id が指定されていないことが分かる例外が投げられる

#### Scenario: 想定外のパス要素

- **WHEN** `jdbc:cloudflare:d1://<UUID>/extra` で接続する
- **THEN** 接続は失敗し、URL 形式の誤りであることが分かる例外が投げられる

### Requirement: 認証情報の解決

ドライバーは account_id を接続プロパティの `user` から、API トークンを `password` から
取得しなければならない（MUST）（DataGrip のユーザー名・パスワード欄と対応させるため。
PLAN.md §4-3）。プログラム利用向けに `accountId` / `apiToken` プロパティによる
等価な経路を提供しなければならない（MUST）。同じ情報が両方の経路で与えられ、かつ
値が異なる場合は、いずれかを黙って採用せず接続を拒否しなければならない（MUST）。
account_id または API トークンが解決できない場合は、どちらが不足しているかが分かる
例外を投げなければならない（MUST）。

#### Scenario: user / password による接続

- **WHEN** `user` に account_id、`password` に API トークンを与えて接続する
- **THEN** その account_id と API トークンが D1 API 呼び出しに使われる

#### Scenario: accountId / apiToken による接続

- **WHEN** `user` / `password` を与えず、`accountId` / `apiToken` プロパティのみを与えて接続する
- **THEN** 接続はそれらの値で行われる

#### Scenario: 両経路で値が矛盾する

- **WHEN** `user` と `accountId` に異なる値を与えて接続する
- **THEN** 接続は失敗し、値が矛盾していることが分かる例外が投げられる

#### Scenario: API トークンの欠落

- **WHEN** account_id のみを与え、API トークンを与えずに接続する
- **THEN** 接続は失敗し、API トークンが不足していることが分かる例外が投げられる（例外メッセージに account_id 以外の秘密は含まれない）

### Requirement: 接続先ベース URL の注入

接続先ベース URL は接続プロパティ `baseUrl` によってのみ上書き可能でなければならず（MUST）、
省略時は `https://api.cloudflare.com` でなければならない（MUST）。JDBC URL の
クエリパラメータやパスによるベース URL の指定を受理してはならない（MUST NOT）
（細工された URL によりトークンの送信先が差し替えられる攻撃面を作らないため。PLAN.md §4-5）。

#### Scenario: プロパティによる差し替え

- **WHEN** `baseUrl` にモックサーバーの URL を与えて接続し、クエリを実行する
- **THEN** すべての HTTP リクエストがそのモックサーバーへ送信される

#### Scenario: URL クエリによる差し替えの拒否

- **WHEN** `jdbc:cloudflare:d1://<UUID>?baseUrl=https://evil.example` で接続する
- **THEN** 接続は失敗し、`https://evil.example` へのリクエストは送信されない

### Requirement: 未知の接続設定の拒否

ドライバーは、認識できない接続プロパティのキー、および JDBC URL のクエリパラメータを
受理してはならない（MUST NOT）。いずれの場合も、問題のキー名を含む例外を投げなければ
ならない（MUST）（設定のタイポが静かに無視されるのを防ぐため。PLAN.md §4-6）。
本 change ではクエリパラメータを 1 つも定義しないため、クエリ文字列を伴う URL は
すべてエラーとなる（PLAN.md §4-4）。

#### Scenario: タイポしたプロパティキー

- **WHEN** `baseURL`（綴り違い）プロパティを与えて接続する
- **THEN** 接続は失敗し、例外メッセージに認識できないキー名 `baseURL` が含まれる

#### Scenario: クエリパラメータ付き URL

- **WHEN** `jdbc:cloudflare:d1://<UUID>?retries=5` で接続する
- **THEN** 接続は失敗し、例外メッセージに認識できないパラメータ名 `retries` が含まれる

### Requirement: 接続確立時の挙動

接続の確立は URL と接続情報の形式検証のみで完了しなければならず、ネットワーク到達性や
トークンの正当性を確認するための HTTP リクエストを送信してはならない（MUST NOT）。
これにより「URL・設定の誤り」と「トークン・ネットワークの問題」が別の操作
（接続確立と有効性確認）で切り分けられる（PLAN.md §4-6）。

#### Scenario: 形式が正しければ接続は成功する

- **WHEN** 到達できないベース URL を与え、形式的に正しい URL と接続情報で接続する
- **THEN** 接続の確立自体は成功し、HTTP リクエストは 1 件も送信されない

### Requirement: 接続の有効性確認

接続の有効性確認は `SELECT 1` を D1 へ実際に送信し、成功した場合にのみ有効
（true）を返さなければならない（MUST）（PLAN.md §4-6）。閉じた接続に対しては
false を返さなければならない（MUST）。タイムアウト引数が負の場合は例外を
投げなければならない（MUST）。認証やネットワークの失敗によって例外を
投げてはならず（MUST NOT）、false を返さなければならない（MUST）。

#### Scenario: 有効な接続

- **WHEN** D1 が成功レスポンスを返す状態で有効性確認を行う
- **THEN** `SELECT 1` が送信され、true が返る

#### Scenario: 認証失敗

- **WHEN** D1 が認証エラーを返す状態で有効性確認を行う
- **THEN** false が返り、例外は投げられない

#### Scenario: 閉じた接続

- **WHEN** 接続を閉じたあとに有効性確認を行う
- **THEN** false が返る

#### Scenario: 負のタイムアウト

- **WHEN** タイムアウトに -1 を指定して有効性確認を行う
- **THEN** 例外が投げられる

### Requirement: 接続のライフサイクル

接続を閉じる操作は冪等でなければならない（MUST）。閉じた接続に対する文の生成など
リソースを必要とする操作は例外を投げなければならない（MUST）。接続を閉じたとき、
その接続から生成された未クローズの文と結果集合も閉じられなければならない（MUST）。

#### Scenario: 二重クローズ

- **WHEN** 接続を 2 回閉じる
- **THEN** 2 回目も例外を投げず、以後の閉鎖状態の問い合わせは true を返す

#### Scenario: 閉じた接続からの文生成

- **WHEN** 閉じた接続から文を生成しようとする
- **THEN** 例外が投げられる

#### Scenario: 接続クローズによる連鎖クローズ

- **WHEN** 文と結果集合を開いたまま接続を閉じる
- **THEN** その文と結果集合も閉鎖状態になる

### Requirement: トランザクション制御の扱い

D1 の HTTP クエリ API は複数リクエストにまたがるトランザクションを提供しないため、
接続は常に自動コミット（autoCommit = true）でなければならない（MUST）。
自動コミットの無効化要求は、成功したように見せかけてはならず（MUST NOT）、
未サポートを表す例外を投げなければならない（MUST）。自動コミットを true に
設定する要求は無操作として成功しなければならない（MUST）。明示的なコミット・
ロールバック要求は未サポートを表す例外を投げなければならない（MUST）。

#### Scenario: 自動コミットの問い合わせ

- **WHEN** 接続の自動コミット設定を問い合わせる
- **THEN** true が返る

#### Scenario: 自動コミットの無効化

- **WHEN** 自動コミットを false に設定しようとする
- **THEN** 未サポートを表す例外が投げられ、設定は true のまま変わらない

#### Scenario: 明示的なコミット

- **WHEN** コミットまたはロールバックを要求する
- **THEN** 未サポートを表す例外が投げられる

### Requirement: ドライバーの自己申告

ドライバーはメジャー／マイナーバージョンを返さなければならず（MUST）、
JDBC 準拠（`jdbcCompliant()`）は false を返さなければならない（MUST）
（完全準拠のための試験を通していないため）。

#### Scenario: 準拠申告

- **WHEN** ドライバーの JDBC 準拠を問い合わせる
- **THEN** false が返る
