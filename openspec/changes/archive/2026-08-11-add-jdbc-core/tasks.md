# Change B: JDBC 縦一本 — タスク

## 1. URL 仕様のレビュー反映

- [x] 1.1 design.md §1（JDBC URL 仕様）と【要レビュー】マークの決定（D3 認証情報の矛盾＝エラー、D5 `setAutoCommit(false)`＝例外）についてユーザーのレビュー結果を design.md に反映し、承認済み／変更点を明記する（変更が出た場合は該当 spec も更新して `openspec validate add-jdbc-core --strict` が通ることを確認）

## 2. 接続設定のパース（spec: jdbc-driver-connection）

- [x] 2.1 事例テストを先に書く: サブプロトコル判定（大文字小文字・null・他ドライバー宛）、database_id の UUID 検証（正常・非 UUID・空・桁数違い）、余分なパス、クエリ文字列、ユーザー情報部付き URL（検証: この時点で `./gradlew test` が赤）
- [x] 2.2 事例テストを先に書く: プロパティ解決（`user`/`password` のみ・`accountId`/`apiToken` のみ・両方一致・両方矛盾・トークン欠落・account_id 欠落・未知キー `baseURL`・`baseUrl` の既定値と上書き）
- [x] 2.3 URL + Properties → 接続設定（account_id / database_id / apiToken / baseUrl）を返す純粋関数と、失敗を表す内部エラー型を実装する（design D2・D3。検証: 2.1・2.2 が緑）
- [x] 2.4 PBT を追加する: 生成した UUID + 大文字小文字・末尾スラッシュのゆらぎで受理され、UUID 以外の任意文字列は必ず拒否されること（検証: `./gradlew test` 緑）

## 3. 例外変換（spec: jdbc-error-mapping）

- [x] 3.1 `D1QueryResult.Failure` に HTTP ステータスコードを持たせ、`D1HttpClient` が設定するようにする（design D7。検証: 既存の `D1HttpClientTest` が緑のまま、ステータス伝播の事例テストが緑）
- [x] 3.2 事例テストを先に書く: 各原因 → 例外サブクラス + SQLState + ベンダーコード + cause の対応（401/403、`errors[]` 単数・複数、リトライ枯渇、転送失敗、応答解釈不能、URL 形式不正）
- [x] 3.3 内部例外・`D1QueryResult.Failure` を `SQLException` 系へ変換する関数を実装する（design §1-3 の表と D7 の判定順。検証: 3.2 が緑）
- [x] 3.4 例外メッセージ・`toString` にトークンとレスポンスボディが含まれないことのテストを追加する（検証: `./gradlew test` 緑）

## 4. 未実装メソッドの委譲基盤（spec: jdbc-error-mapping）

- [x] 4.1 `Connection` / `Statement` / `ResultSet` / `ResultSetMetaData` の全メソッドが `SQLFeatureNotSupportedException`（`0A000`、インターフェース名 + メソッド名入りメッセージ）を投げる委譲先クラスを `internal/` に実装する（design D6。検証: コンパイルが通り、代表メソッドを呼ぶテストが緑）
- [x] 4.2 委譲先が未実装であることのテストを追加する: 代表的な未サポートメソッド（スクロール可能 ResultSet 生成、`getMetaData()` など）が `0A000` で失敗し、null や 0 を返さないこと（検証: `./gradlew test` 緑）

## 5. Driver と登録（spec: jdbc-driver-connection / build-distribution）

- [x] 5.1 事例テストを先に書く: `acceptsURL` の真偽、他人宛 URL での `connect()` が null、自分宛不正 URL での `08001`、`jdbcCompliant()` = false、バージョン申告
- [x] 5.2 `D1Driver` を実装し、`src/main/resources/META-INF/services/java.sql.Driver` を追加する（検証: 5.1 が緑）
- [x] 5.3 `DriverManager.getDriver("jdbc:cloudflare:d1://<UUID>")` が明示的なクラスロードなしに本ドライバーを返すテストを追加する（検証: `./gradlew test` 緑）

## 6. Connection（spec: jdbc-driver-connection）

- [x] 6.1 事例テストを先に書く（MockWebServer）: `connect()` がリクエストを 1 件も送らないこと、`isValid()` が `SELECT 1` を送って true/false を返すこと（成功・認証エラー・接続不能・閉鎖済み・負のタイムアウト）、close の冪等性、閉じた接続からの `createStatement()` が例外、autoCommit の問い合わせと `setAutoCommit(false)` / `commit()` / `rollback()` の `0A000`
- [x] 6.2 `D1Connection` を実装する（委譲基盤の上に `createStatement` / `close` / `isClosed` / `isValid` / autoCommit 系を override。design D4・D5。検証: 6.1 が緑）
- [x] 6.3 接続クローズ時に未クローズの文・結果集合も閉じる連鎖クローズを実装しテストする（検証: `./gradlew test` 緑）

## 7. Statement / ResultSet（spec: jdbc-statement-resultset）

- [x] 7.1 事例テストを先に書く（MockWebServer）: `executeQuery` の行あり／0 行、`executeUpdate` の `meta.changes` あり／なし、`execute()` の true/false と `getResultSet` / `getUpdateCount` / `getMoreResults`、D1 エラー時の例外
- [x] 7.2 事例テストを先に書く: ResultSet のカーソル（初期位置・末尾・前進前アクセス）、列指定（1 始まり・範囲外・列名の大文字小文字・存在しない列名・同名列）、型変換表の全ケース、NULL と `wasNull()` の更新、JSON 配列値での `0A000`
- [x] 7.3 `D1ResultSet` と `D1ResultSetMetaData`（列数・列名・ラベル）を実装する（design D8。検証: 7.2 が緑）
- [x] 7.4 `D1Statement` を実装する（design D9 の結果集合有無判定と D10 の寛容な扱い。検証: 7.1 が緑）
- [x] 7.5 ライフサイクルのテストと実装: 文クローズによる結果集合クローズ、再実行での入れ替え、閉じた文での実行が例外（検証: `./gradlew test` 緑）
- [x] 7.6 型変換の PBT を追加する: 任意の JSON スカラー値に対し、取得できる型では例外なく値が一致し、取得できない型では例外になること（検証: `./gradlew test` 緑）

## 8. 配布物（spec: build-distribution）

- [x] 8.1 shaded JAR に `META-INF/services/java.sql.Driver` が残り、記載クラスが同 JAR 内に存在することを検証するタスクまたはテストを追加する（検証: `./gradlew shadowJar` 緑。サービスファイルを一時的に外すと失敗することも確認して戻す）
- [x] 8.2 shaded JAR のみを classpath に置いた ServiceLoader 列挙で本ドライバーが 1 件発見されることを確認する（検証: 8.1 の検証タスクまたは手動確認手順の実行結果を記録）

## 9. 統合テスト（spec: build-distribution / jdbc-* 全般）

- [x] 9.1 `src/test/kotlin/dev/thinkami/d1jdbc/integration/` に、環境変数から接続情報を読み `CLOUDFLARE_API_TOKEN` の有無で `enabledIf` するテスト基盤（一意な `it_` プレフィックス生成と `afterSpec` の `DROP TABLE IF EXISTS`）を作る（design D11。検証: 環境変数を外した実行でスキップされ `./gradlew test` が緑）
- [x] 9.2 縦一本の統合テストを書く: 接続 → `SELECT 1` → `CREATE TABLE it_xxx` → `INSERT`（整数・実数・文字列・NULL・日本語文字列）→ `SELECT` で値と型を検証 → `DROP TABLE`（検証: 環境変数がある状態で `./gradlew test` 緑）
- [x] 9.3 実 D1 に対する異常系の統合テストを書く: 不正なトークンでの `isValid()` = false と `28000`、存在しないテーブルへの `SELECT` で `42000`（検証: 同上。トークン値をログ・メッセージに出さないこと）

## 10. 完了ゲート（PLAN.md §3 change B）

- [x] 10.1 環境変数なしで `./gradlew test` 全緑（統合テストがスキップされること、`verifyRuntimeDependencies` を含む `./gradlew check` が緑でランタイム依存が増えていないこと）
- [x] 10.2 環境変数ありで `./gradlew test` 全緑 = **実 D1 への SELECT が通る**（完了ゲート）。テスト用テーブルが残っていないことを確認する
- [x] 10.3 `./gradlew shadowJar` 緑（relocation 検証 + サービスファイル検証を含む）
- [x] 10.4 `openspec validate add-jdbc-core --strict` が通ることを確認し、変更一式を未署名でコミットする（push はしない）
