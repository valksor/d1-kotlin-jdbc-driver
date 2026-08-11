# Change B: JDBC 縦一本 — 設計

## Context

change A で `dev.thinkami.d1jdbc.internal` に JSON コーデック・`D1HttpClient`（リトライ込み）・
SQL 分類器が揃っている（動機は proposal.md、要件は 4 つの delta spec を正とする）。
本 change はその上に `java.sql.*` の実装を載せ、`DriverManager` から実 D1 へ
`SELECT` が通る縦一本を作る。

本 design の中心は **§1 の JDBC URL 仕様**である。URL は公開後に後方互換の縛りが生じ、
DataGrip 側の設定手順（change C の README）もこれに依存するため、実装が広がる前に
ここでレビューを受ける（PLAN.md §3 change B）。§1 は PLAN.md §4 の確定事項を
実装可能な粒度まで具体化した転記であり、PLAN.md との差分は D3・D5 に明記した。

## Goals / Non-Goals

**Goals:**

- JDBC URL 仕様をレビュー可能な 1 枚の表に落とし、実装・テスト・README がすべて
  これを参照できる状態にする
- `internal/` 層の API をほぼそのまま使い、JDBC 層は「変換」に徹する構造にする
- 未実装メソッドの扱いを 1 か所に集約し、change C で `override` を足すだけで
  機能が増える形にする
- 統合テストを「トークンがある環境でだけ動く追加レイヤー」として導入し、
  `./gradlew test` の常時緑を壊さない

**Non-Goals:**

- 性能最適化（接続プール・行のストリーミング・フェッチサイズ）。D1 は 1 リクエスト =
  全行返却であり、本 change は全行をメモリに持つ
- JDBC 4.3 完全準拠。`jdbcCompliant()` は false を返す
- URL クエリパラメータの実装（§9 で候補の洗い出しのみ）

## Decisions

### 1. JDBC URL 仕様の確定形【レビュー承認済み 2026-08-11・PLAN.md §4 の転記】

#### 1-1. 形式

```
jdbc:cloudflare:d1://<database_id>
```

| 要素 | 内容 |
| --- | --- |
| サブプロトコル | `jdbc:cloudflare:d1:`（製品名ベースの多段コロン。`jdbc:oracle:thin:` と同じ慣行）。照合は大文字小文字を区別しない |
| ホスト部 | database_id（UUID 形式）。**必須** |
| パス | 空、または `/` のみ許容。それ以外はエラー |
| クエリ | **常にエラー**（本 change では 1 つも定義しない。§9 参照） |
| ユーザー情報部（`user:pass@`） | **エラー**（トークンを URL に含めさせないため） |
| account_id | URL には含めない |

作者名は URL に出さず、パッケージ名 `dev.thinkami.d1jdbc` で表現する（PLAN.md §4-1）。

#### 1-2. 接続プロパティ（認識するキーの全量）

| キー | 意味 | 必須 | 既定値 |
| --- | --- | --- | --- |
| `user` | account_id | ○（`accountId` との択一） | — |
| `password` | API トークン | ○（`apiToken` との択一） | — |
| `accountId` | account_id（プログラム利用向けの等価経路） | 同上 | — |
| `apiToken` | API トークン（同上） | 同上 | — |
| `baseUrl` | 接続先ベース URL | — | `https://api.cloudflare.com` |

この 5 つ以外のキーはすべてエラー（キー名は大文字小文字を区別して照合する。
`baseURL` はエラーになる）。

#### 1-3. 例外の割り当て（PLAN.md §4-6）

| 原因 | 例外 | SQLState |
| --- | --- | --- |
| URL・プロパティの形式不正 | `SQLNonTransientConnectionException` | `08001` |
| 認証・認可の失敗 | `SQLInvalidAuthorizationSpecException` | `28000` |
| SQL の構文・意味エラー | `SQLSyntaxErrorException` | `42000` |
| リトライ枯渇・接続不能・サーバーエラー | `SQLTransientConnectionException` | `08006` |
| 応答を解釈できない | `SQLNonTransientConnectionException` | `08000` |
| 未実装機能 | `SQLFeatureNotSupportedException` | `0A000` |

`08000` は PLAN.md §4-6 の表にない追加分（応答解釈不能を「形式不正」とも
「一時的失敗」とも扱えないため、接続例外クラスの汎用 SQLState を割り当てた）。
【レビュー承認済み 2026-08-11】検討した代替は `08006` に寄せる案（利用者が無駄に
再試行し続ける）と `08001` に寄せる案（自分の設定を疑う方向へ誤誘導する）。

#### 1-4. トークンの扱い

- トークン種別（User API Token / Account API Token）は区別せず両対応。そのため
  ドライバーは `/accounts/` 配下の D1 API のみを呼び、`/user/*` 系
  （`/user/tokens/verify` 等）は一切使わない（PLAN.md §4-3。change A の
  `d1-http-client` spec で既に要件化済み）
- Global API Key（`X-Auth-Email` / `X-Auth-Key`）は非対応

#### 1-5. 参考実装との非互換

afkfish / isaac-mcfadyen の d1-jdbc-driver とは **URL 互換性を意図的に持たない**
（PLAN.md §4-7）。既存 URL の移行手段は提供しない。考慮漏れではなく、
サブプロトコルと認証情報の受け渡しを本ドライバーの方針（トークンを URL に置かない・
DataGrip の Password 欄に一致させる）で独自に決めた結果である。

### 2. URL のパースは自前で行う（`java.net.URI` に委ねない）

`jdbc:cloudflare:d1://<uuid>` は `URI` から見ると scheme `jdbc` の不透明 URI であり、
ホスト部を取り出すには接頭辞を剥がして再パースする二度手間になる。さらに
`URI` はホスト名として許す文字が実装依存で、UUID 以外の入力に対する
エラーメッセージが利用者に伝わりにくい。接頭辞を剥がしたあとは
「`?`・`#` の有無 → ユーザー情報部（`@`）の有無 → `/` での分割」という単純な走査で
十分なため、自前パーサとする。UUID の検証は `java.util.UUID.fromString` に頼らず
（`fromString` は桁数の緩い入力も受理する）、`8-4-4-4-12` の 16 進形式を明示的に
照合する。パーサは純粋関数（`String` + `Properties` → 接続設定 or 失敗）とし、
ネットワークに触れないので PBT・事例テストで網羅できる。

### 3. 認証情報の優先順位: 矛盾は黙って解決せずエラーにする【PLAN.md への追加・レビュー承認済み 2026-08-11】

`DriverManager.getConnection(url, user, password)` は user/password を Properties に
詰めて渡すため、`user`/`password` と `accountId`/`apiToken` は同じ `Properties` 上で
共存しうる。PLAN.md §4-3 は「優先順位を design.md に明記する」としているが、
本設計では **単純な優先順位ではなく、値が食い違う場合はエラー** とする。

- 片方だけ指定 → それを使う
- 両方指定・値が同一 → その値を使う
- 両方指定・値が異なる → `08001` で接続を拒否

理由: 優先順位方式だと「DataGrip の Password 欄を直したのに Advanced タブの
`apiToken` が勝っていて古いトークンが飛ぶ」といった無言の取り違えが起きる。
未知キーをエラーにする方針（PLAN.md §4-6）と同じく、静かな取り違えを避ける側に倒す。
代替案（`user`/`password` を常に優先）は実装が単純だが、上記の事故を検出できない。

### 4. 接続確立はネットワークに触れない。疎通確認は `isValid()` が担う

`connect()` は URL・プロパティの形式検証と設定オブジェクトの組み立てのみを行い、
HTTP リクエストを送らない。これにより「URL・設定の誤り（`connect()` が即座に
`08001` で失敗）」と「トークン・ネットワークの問題（`isValid()` が false、
またはクエリ実行時に `28000` / `08006`）」が別の操作で切り分けられる（PLAN.md §4-6）。
`isValid()` は `SELECT 1` を実送信し、例外を握りつぶして true/false に落とす
（JDBC の契約どおり、引数が負のときだけ例外）。

代替案（`connect()` の中で `SELECT 1` を打って疎通確認する）は DataGrip の
Test Connection が 1 手で完了する利点があるが、接続のたびに 1 往復増え、
かつ失敗理由が「接続できない」に丸まる。JetBrains の Test Connection は
`isValid()` を呼ぶため、切り分けの利点を採る。

### 5. トランザクション: `setAutoCommit(false)` は例外にする【PLAN.md への追加・レビュー承認済み 2026-08-11】

D1 の HTTP クエリ API は 1 リクエスト 1 文で、複数リクエストにまたがる
トランザクションを提供しない。したがって autoCommit は常に true で固定し、
`setAutoCommit(false)` / `commit()` / `rollback()` は `0A000` で失敗させる。

代替案は「`setAutoCommit(false)` を黙って無視して true のままにする」だが、
アプリケーションが更新をトランザクション境界で守っているつもりで守られていない
状態になる。失敗を早く見せる側に倒す。IDE 側で「Manual commit」モードを選ぶと
エラーになるが、それは実態に忠実な挙動であり、change C の README で明示する。

### 6. 未実装メソッドは「全メソッド例外」の委譲先を手書きし `by` で委ねる

`java.sql.Connection` / `Statement` / `ResultSet` / `ResultSetMetaData` それぞれに、
全メソッドが `SQLFeatureNotSupportedException`（`0A000`、メッセージにインターフェース名と
メソッド名を含む）を投げる実装クラスを用意し、本体クラスは `by` でそれに委譲したうえで
サポートするメソッドだけ `override` する（PLAN.md §5）。委譲先クラスは
`internal/` に置き、公開 API には出さない。

代替案の動的プロキシ（`java.lang.reflect.Proxy` + `InvocationHandler`）は記述量が
少ないが、(a) リフレクション経由になり shaded JAR / 将来の実行環境で扱いが増える、
(b) 静的に「どのメソッドを override したか」が見えない、(c) `by` 委譲という
PLAN.md §5 の方針から外れる、ため採らない。委譲先の手書き量は多いが一度きりで、
change C はここに `override` を足すだけで済む。

なお `getMetaData()`（`DatabaseMetaData`）は change C の対象なので、本 change では
委譲先の既定動作どおり `0A000` を投げる。`unwrap` / `isWrapperFor` と
`Connection.getSchema` 等の問い合わせ系のうち、JDBC が例外を許さないものは
本体側で最小実装する。

例外として、JDK の default 実装をそのまま使うメソッドが 6 つある
（`beginRequest` / `endRequest` / `enquoteLiteral` / `enquoteIdentifier` /
`isSimpleIdentifier` / `enquoteNCharLiteral`）。前 2 つは JDBC 仕様が「no-op のヒント」と
定めており、投げると接続プールを持つホストを壊しかねない。後 4 つは JDK が正しい
実装を提供しているので、投げるより使うほうが利用者の利益になる。これら以外の
328 メソッドはすべて `0A000` を投げ、リフレクションで全メソッドを走査するテストで
生成漏れを機械的に検出する。

### 6-2. ドライバー登録は ServiceLoader + 静的初期化子の両方が要る【PLAN.md §5 の訂正・実装時に判明】

PLAN.md §5 と `openspec/config.yaml` は「ドライバー登録は ServiceLoader のみ
（static 初期化ハック不要）」としていたが、これは JDK の実装と両立しない。
`DriverManager.ensureDriversInitialized()`（JDK 21）は ServiceLoader で見つけた
`java.sql.Driver` 実装を **生成するだけ** で、`registerDriver` を呼ばない。
`getDriver` / `getConnection` が探索する `registeredDrivers` は
`DriverManager.registerDriver()` でしか埋まらないため、静的初期化子が無いと
永久に登録されない（実測でも ServiceLoader は成功、`getDrivers()` は空だった）。

したがって本ドライバーは次の 2 つを両方持つ。

1. `META-INF/services/java.sql.Driver` — ServiceLoader にクラスを発見・生成させる
2. クラス初期化時の `DriverManager.registerDriver(D1Driver())` — 実際に登録する

JDBC 4.0 が不要にしたのは **利用者側の** `Class.forName("...Driver")` であって、
ドライバー側の登録ブロックではない。PostgreSQL / MySQL / SQLite の各ドライバーも
例外なくこの形を採っている。よって静的初期化子は「ハック」ではなく登録機構の片翼であり、
要件は「利用者が明示的なクラスロードをしなくてよいこと」として spec に書き直した。

Kotlin では `companion object` の `init` ブロックが外側クラスの `<clinit>` から実行される
ため、Java の static ブロックと同じ意味になる。登録は 1 インスタンスのみで、
`D1Driver()` を手で生成しても二重登録は起きない。

### 7. 例外変換のための internal 層への最小追加: 失敗に HTTP ステータスを持たせる

認証失敗（`28000`）と SQL エラー（`42000`）を区別するには、`errors[]` のコードだけでは
足りない（Cloudflare のエラーコード体系は文書化が薄く、コード表への依存は脆い）。
そこで `D1QueryResult.Failure` に HTTP ステータスコードを持たせ、JDBC 層は
次の順で判定する。

1. HTTP 401 / 403 → `SQLInvalidAuthorizationSpecException`（`28000`）
2. それ以外の失敗で `errors[]` がある → `SQLSyntaxErrorException`（`42000`、
   ベンダーコードに D1 のコードを設定）
3. `D1RetryExhaustedException` / `D1ServerErrorException` / `D1TransportException`
   → `SQLTransientConnectionException`（`08006`）
4. `D1ResponseFormatException` → `SQLNonTransientConnectionException`（`08000`）

`Failure` へのフィールド追加は change A の `d1-http-client` spec の要件を変えない
（同 spec は HTTP ステータスの非公開を要求していない）ため、delta spec は起こさない。
判定順を「ステータス優先」にしたのは、認証エラーが SQL の話に化けるのを防ぐため。
SQLState `42000`（syntax error or access rule violation）はテーブル不在等も含む
広いクラスなので、D1 の `errors[]` を一括でここに割り当てるのは妥当と判断した。

### 8. 値の型変換は「JSON の型を保ったまま要求された型へ寄せる」

change A の `JsonValue`（`JsonLong` / `JsonDouble` / `JsonString` / `JsonBoolean` /
`JsonNull`）をそのまま行データとして保持し、`getXxx` の呼び出し時に変換する
（spec `jdbc-statement-resultset` の変換表が正）。列の値を事前に Java 型へ
正規化しないのは、`getString` と `getLong` で必要な情報が違う（整数/実数の区別）ためで、
これは change A の D4（Long/Double を分ける判断）を JDBC 側で活かす形になる。

`JsonArray` / `JsonObject` が値として現れた列（D1 の BLOB は整数の配列で返る）は
`0A000` を投げる。中途半端に文字列化して返すと、DataGrip 上で壊れたデータが
正しい値のように見えるため。BLOB 対応は将来の change とする。

### 9. `execute()` の結果集合有無は「行があるか、または読み取り専用文か」で判定

D1 の応答は更新文でも `results: []` を返すため、応答だけからは「0 行の SELECT」と
「UPDATE」を区別できない。そこで change A の SQL 分類器（`SqlClassifier.isReadOnly`）を
併用し、**行が 1 件以上ある、または文が読み取り専用と判定される** 場合に
結果集合ありとする。分類器はリトライ判定と同じものを使い回すので新規の判定ロジックは
増えない。

一方 `executeQuery` / `executeUpdate` は寛容に扱う（`executeQuery` は更新文でも
空の結果集合を返し、`executeUpdate` は SELECT でも変更行数 0 を返す）。JDBC の厳密な
契約は「不適切な文なら例外」だが、D1 側に確実な判定材料がなく、分類器の誤判定で
正しいクエリを弾く方が害が大きい。IDE のコンソールは `execute()` を使うため実害は小さい。

### 10. 統合テストは別ソースセットにせず、`enabledIf` でゲートする

`src/test/kotlin/.../integration/` にパッケージを分け、Kotest の `enabledIf` で
`CLOUDFLARE_API_TOKEN` の有無を見てスペック単位で無効化する（PLAN.md §6-3）。
Gradle の別ソースセット・別タスクにしないのは、`./gradlew test` 一発で
「あるなら実行、無いならスキップ」が成立し、CI（change C）でも同じコマンドで
済むため。テーブル名は `it_` + 実行ごとに一意な接尾辞とし、各スペックの
`afterSpec` で `DROP TABLE IF EXISTS` する。接続情報は環境変数から読み、
値をアサーションメッセージやログに出さない。

統合テストのカバー範囲は縦一本の確認に絞る: 接続 → `SELECT 1` → `CREATE TABLE` →
`INSERT` → `SELECT`（型ごとの値と NULL）→ `DROP TABLE`。

### 11. 将来のクエリパラメータ候補の洗い出し（PLAN.md §4-4。実装はしない）

本 change ではクエリパラメータを 1 つも実装せず、すべてエラーにする。将来
必要になりうる候補は以下で、いずれも D1 API のオプションではなく
**ドライバー挙動の設定**である。導入時は「Properties 限定にするか、URL クエリにも
出すか」を候補ごとに判断する（`baseUrl` と同様、送信先や認証に影響するものは
Properties 限定）。

| 候補 | 内容 | 想定される既定値 |
| --- | --- | --- |
| `maxRetries` / `retryBackoff` | 読み取り専用クエリのリトライ回数・間隔 | 3 回 / 250-500-1000ms |
| `connectTimeout` / `requestTimeout` | HTTP のタイムアウト | 10 秒 / 60 秒 |
| `useRawEndpoint` | D1 の `/raw` を使い列順を保持する | false |
| `sessionMode` | D1 Sessions API（read replica の整合性モード） | 無効 |
| `hideInternalTables` | `_cf_*` / `sqlite_*` の除外（change C の実装に付随） | true |
| `pragmaCacheTtl` | `PRAGMA table_info` 結果のキャッシュ（change C） | 有効 |

## Risks / Trade-offs

- [URL 仕様は公開後に変えられない] → 実装が広がる前の本 change でレビューを受ける。
  §1 を単一の正とし、実装・テスト・README すべてがここを参照する
- [全行をメモリに保持する] → D1 は 1 リクエストで全行を返す API なので選択の余地がない。
  大きな結果集合はドライバー以前に D1 側の制約に当たる。LIMIT を促すのは利用者の責務
- [矛盾する認証情報をエラーにすると、既存の接続設定が動かなくなる場面がありうる] →
  本ドライバーは未公開で既存利用者がいないため、厳しい側から始める。
  緩める変更は後方互換だが、その逆は非互換
- [`setAutoCommit(false)` の例外化で IDE の一部モードが使えない] → 実態に忠実。
  change C の README に「D1 はトランザクション非対応」と明記する
- [`execute()` の判定が SQL 分類器の精度に依存する] → 誤判定しても
  「0 行の SELECT が更新件数 0 として見える」程度で、データは壊れない。
  change C の PRAGMA 対応時に分類器の扱いを見直す
- [統合テストが実 D1 の状態に依存する] → `it_` プレフィックス + 一意な接尾辞 +
  `afterSpec` の `DROP TABLE IF EXISTS`。消し残しても次回の実行を妨げない
- [認証エラーの判定を HTTP 401/403 に依存する] → Cloudflare が別ステータスで
  認証エラーを返す可能性は残る。その場合も `42000` に落ちるだけで接続は失敗し、
  D1 のメッセージは例外に含まれるため利用者は原因に到達できる

## Open Questions

- `ResultSetMetaData` の SQL 型申告（`getColumnType` / `getColumnTypeName`）: D1 は
  列の宣言型を返さないため、値からの推測か `PRAGMA table_info` の参照が必要になる。
  DataGrip のグリッド表示に必要になった時点で change C で決める（本 change の
  spec は列数・列名のみを要求しているので、後から足しても既存要件は変わらない）
- `Statement.setQueryTimeout` / `setFetchSize` の扱い: 現状は `0A000`。無視して
  成功させるべきかは DataGrip の実挙動を見てから（change C）判断する
- 【change C への宿題】REST `/query` の複数文 1 リクエストが Workers バインディング
  `batch()` と同等の原子性（1 文でも失敗したら全体ロールバック）を持つかを実 D1 で
  実験し、持つ場合は `executeBatch()` をそこへ写像することを change C のバッチ設計で
  検討する。DataGrip のグリッド Submit（複数行編集の一括送信）がこの恩恵を受けるかは、
  DataGrip が Submit で `executeBatch()` を使うか 1 文ずつ `executeUpdate()` を呼ぶかに
  依存するため、change C の DataGrip 目視確認で観察して判断する。なお `setAutoCommit(false)`
  の裏で文をバッファして commit 時にまとめ送りする「トランザクション偽装」は、
  `executeUpdate()` の戻り値契約と read-your-writes を壊すため行わない（D5 は維持）
