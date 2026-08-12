# complete-jdbc-driver — Proposal

## Why

change B で JDBC 縦一本（Driver / Connection / Statement / ResultSet、実 D1 への SELECT、
DataGrip Test Connection 緑）が通ったが、DataGrip の本来の用途にはまだ届いていない:
スキーマツリーは出ず（`getMetaData()` が `0A000`）、パラメータ付きクエリ・バッチ・
生成キーも未実装で、CI と利用手順のドキュメントも無い。PLAN.md §3 の change C として
ドライバーを完成させ、完了ゲート「CI 緑 + ユーザーの DataGrip 目視確認」を満たす。

## What Changes

- **DatabaseMetaData 系の実装**: DataGrip のイントロスペクションが通る範囲の
  `DatabaseMetaData` / `ResultSetMetaData` 拡充。テーブル・列・主キー・外部キー列挙
  （`PRAGMA table_info` / `PRAGMA foreign_key_list` ベース、PLAN.md §5 の観点 3–6）、
  内部テーブル（`_cf_*` / `sqlite_*`）の除外、`getDriverName()` によるサポート範囲の自己申告
- **PreparedStatement**: パラメータバインド（D1 API の params）、executeQuery /
  executeUpdate / 生成キー・バッチ対応
- **バッチ実行と生成キー**: `Statement.executeBatch()` は複数文 1 リクエスト（原子的、
  PLAN.md §7 の実測結果前提）、`PreparedStatement` のバッチはリクエスト分割（非原子的）。
  `meta.last_row_id` → `getGeneratedKeys()`
- **PRAGMA 横取り**: D1 非対応の PRAGMA へ静的応答を返し、IDE イントロスペクションを
  通す（PLAN.md §5 の観点 2）
- **warnings チェーンの仕様化**: 「warnings は常に空（null）」を要件として明文化
  （change B からの申し送り。実装は change B で修正済み、spec が未記載）
- **CI**: GitHub Actions でユニットテスト + PBT のみ実行（トークン不要、PLAN.md §2）
- **README 整備**: サポート範囲（JetBrains IDE の Database Tools のみ）の明記、
  DataGrip 設定手順、DataGrip 目視確認用シードスクリプト

## Capabilities

### New Capabilities

- `jdbc-database-metadata`: `DatabaseMetaData` の外部挙動 — ドライバー名・バージョン、
  テーブル / 列 / 主キー / 外部キーの列挙、内部テーブルの除外、識別子クォート、
  `table_info` 結果のキャッシュと DDL 時のクリア
- `jdbc-prepared-statement`: `PreparedStatement` の外部挙動 — パラメータバインドの
  規則（型変換・NULL・未設定パラメータ）、実行 API、バッチ（リクエスト分割・非原子的）

### Modified Capabilities

- `jdbc-statement-resultset`: `Statement.executeBatch()`（複数文 1 リクエスト・原子的・
  `int[]` への写像）、`getGeneratedKeys()`、D1 非対応 PRAGMA の横取り応答を要件に追加
- `jdbc-driver-connection`: warnings チェーンが常に空である要件を追加（change B 申し送り）。
  `Connection.getMetaData()` が機能する `DatabaseMetaData` を返す要件を追加
  （現状は `0A000` で DataGrip が「DBMS: UNKNOWN」表示）

## Impact

- **コード**: `D1DatabaseMetaData.kt` / `D1PreparedStatement.kt` の新規追加、
  `D1Connection` / `D1Statement` / `D1ResultSet` の拡張。ランタイム依存は増やさない
  （kotlin-stdlib のみを維持）
- **CI / リポジトリ**: `.github/workflows/` の新規追加（ユニットテストのみ・シークレット
  不使用）、README 書き換え、シードスクリプト（`seed.sql` またはシード用 Gradle タスク）追加
- **テスト**: MockWebServer 台本の追加（PRAGMA 横取り・バッチ・生成キー・内部テーブル除外）、
  統合テスト追加（`getImportedKeys()` 等）、SQL 分類・クォートまわりの PBT 追加
- **完了ゲート**: CI 緑 + ユーザーの DataGrip 目視確認（スキーマツリー・外部キー表示・
  `_cf_*` 非表示・グリッド編集）。接続確認は change B で実施済みのため再実施不要
  （PLAN.md §7）

## Non-goals

- D1 Sessions API・リトライ / タイムアウト等の JDBC URL クエリパラメータ
  （PLAN.md §4-4: 今回は実装しない）
- 明示的トランザクション（`setAutoCommit(false)` / commit / rollback）のサポート
  （D1 HTTP API に対話的トランザクションが無い）
- JetBrains IDE 以外の JDBC ホスト（アプリケーション組み込み等）の動作保証
- CI での統合テスト実行（トークンを CI に置かない。PLAN.md §2）
- 参考実装との URL・挙動互換（PLAN.md §4-7）
