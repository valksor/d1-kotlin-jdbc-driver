# Change B: JDBC 縦一本（Driver / Connection / Statement / ResultSet）

## Why

change A で `internal/` 層（Json / D1HttpClient / SqlClassifier）が揃ったが、
まだ `java.sql.*` の型を 1 つも公開していないため「JDBC ドライバー」としては動かない。
本 change で Driver → Connection → Statement → ResultSet の**縦一本**を通し、
実 D1 への `SELECT` が JDBC API 経由で成功する状態（PLAN.md §3 change B の完了ゲート）にする。
あわせて、以降のすべての機能の入口となる **JDBC URL 仕様（PLAN.md §4）を design.md に転記して
レビュー可能な形にする**。URL 仕様は一度公開すると後方互換の縛りが生じるため、
実装が広がる前のこの地点でレビューを受ける。

## What Changes

- **JDBC URL の受理と接続情報の解決**
  - `jdbc:cloudflare:d1://<database_id>` のパースと検証（PLAN.md §4-1/§4-2/§4-6）。
    他人宛 URL は `acceptsURL()` = false / `connect()` = null、自分宛だが不正なら SQLException
  - user 欄 = account_id / password 欄 = API トークン。Properties キー
    （`accountId` / `apiToken`）による等価経路と優先順位を design.md で確定（PLAN.md §4-3）
  - `baseUrl` は Properties 限定で注入可能（URL クエリでは不可。PLAN.md §4-5）
  - 未知の Properties キー・URL クエリパラメータはエラー（タイポの静かな無視を防ぐ）
  - database_id の UUID 形式検証は接続時に実施
- **ServiceLoader によるドライバー登録**（`META-INF/services/java.sql.Driver`）。
  static 初期化での `DriverManager.registerDriver` ハックは行わない（PLAN.md §5）
- **Connection の最小実装**: `createStatement()` / `close()` / `isClosed()` /
  `isValid()`（`SELECT 1` を実送信。PLAN.md §4-6）/ 読み取り専用・オートコミット等の
  問い合わせ系。トランザクション制御の扱いは design.md で決定しレビューを受ける
- **Statement / ResultSet の最小実装**: `executeQuery()` / `executeUpdate()` / `execute()`、
  順方向カーソル、列名・列インデックス両方でのアクセス、D1 の JSON 値から
  JDBC 型（`getString` / `getInt` / `getLong` / `getDouble` / `getBoolean` / `getObject` 等）への
  マッピングと `wasNull()`。`ResultSetMetaData` は列名・列数を返す最小実装のみ
- **未実装メソッドの委譲**: JDBC の全メソッドを `SQLFeatureNotSupportedException` で返す
  デフォルト実装を用意し、`by` 委譲でサポート済みメソッドだけ override（PLAN.md §5）
- **D1ClientException 系 → SQLException 系への変換**（change A の design D5 が
  change B の責務と定めたもの）。PLAN.md §4-6 の対応表（形式不正 = 08001 /
  認証失敗 = 28000 / SQL 構文エラー = 42000 / リトライ枯渇 = 08006 / 未実装 = 0A000）に従う
- **統合テスト**の導入: `CLOUDFLARE_API_TOKEN` の有無による Kotest `enabledIf` ゲート、
  実 DB `d1-jdbc-driver-test`、`it_` プレフィックスのテーブルと teardown（PLAN.md §6-3）
- design.md での洗い出し（実装はしない）: 将来のクエリパラメータ候補（PLAN.md §4-4）、
  参考実装との URL 非互換を明記（PLAN.md §4-7）

### Non-goals（スコープ外）

- `DatabaseMetaData` 系（`getTables` / `getColumns` / `getImportedKeys` / `getDriverName` 等）→ change C
- `PreparedStatement` / バッチ実行 / `getGeneratedKeys()` → change C
- PRAGMA 横取り・内部テーブル（`_cf_*` / `sqlite_*`）除外・`PRAGMA table_info` キャッシュ → change C
- CI（GitHub Actions）・README 整備・DataGrip での目視確認 → change C
- D1 の `/raw` エンドポイント・Sessions API・URL クエリパラメータの実装（PLAN.md §4-4 は洗い出しのみ）
- `Statement` のスクロール可能／更新可能 ResultSet、フェッチサイズ制御、タイムアウト設定

## Capabilities

### New Capabilities

- `jdbc-driver-connection`: JDBC URL の受理・パース・検証、認証情報と `baseUrl` の解決規則、
  ServiceLoader によるドライバー登録、Connection のライフサイクルと `isValid()` の挙動
- `jdbc-statement-resultset`: `Statement` の実行 API（クエリ／更新／汎用）と `ResultSet` の
  カーソル・列アクセス・型マッピング・`wasNull()`、`ResultSetMetaData` の最小挙動
- `jdbc-error-mapping`: `D1ClientException` 系および D1 API の `errors[]` から
  `SQLException` サブクラス + SQLState への変換規則、未実装メソッドの
  `SQLFeatureNotSupportedException`、シークレットを含まないメッセージ

### Modified Capabilities

- `build-distribution`: 配布 JAR に `META-INF/services/java.sql.Driver` が含まれ shadowJar 後も
  失われないこと（新規要件）。および「ネットワーク不要のテスト実行」要件を、統合テストが
  実在する前提（環境変数の有無で自動ゲート）に合わせて更新

## Impact

- 新規ファイル: `src/main/kotlin/dev/thinkami/d1jdbc/` 配下に `D1Driver.kt` / `D1Connection.kt` /
  `D1Statement.kt` / `D1ResultSet.kt` / `D1ResultSetMetaData.kt`、
  `internal/` に URL パーサ・未実装メソッド委譲の基盤・例外変換、
  `src/main/resources/META-INF/services/java.sql.Driver`
- 新規テスト: MockWebServer による Driver/Connection/Statement/ResultSet の事例テスト、
  URL パースの PBT、`src/test/.../integration/` の統合テスト（enabledIf ゲート）
- 既存コードへの影響: `internal/` 層の API は原則そのまま利用する。JDBC 層に必要な情報が
  不足する場合のみ最小限の追加を行う（change A の spec を壊す変更はしない）
- 依存関係: 追加なし（ランタイムは kotlin-stdlib のみを維持。`java.sql` は JDK 同梱）
- シークレット: 統合テストが `CLOUDFLARE_ACCOUNT_ID` / `CLOUDFLARE_API_TOKEN` /
  `CLOUDFLARE_D1_DATABASE_ID` を参照する。値はコード・ログ・アサーションメッセージに出さない
