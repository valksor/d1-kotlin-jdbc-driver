# Change C: 完成 — タスク

## 1. 共通基盤（ローカル行 ResultSet・分類器拡張・クォート）

- [x] 1.1 ローカル行データから `D1ResultSet` を構築するテストを書く（列構成・カーソル・型変換・クローズが main spec の挙動と一致すること）→ ファクトリを実装して緑にする（`./gradlew test`）
- [x] 1.2 SQL 分類器の PRAGMA 検出・DDL（CREATE / ALTER / DROP）検出のユニットテスト + PBT を書く → 分類器を拡張して緑にする
- [x] 1.3 PRAGMA 用識別子クォート関数の PBT（任意文字列で構造破壊なし・`"` の二重化）を書く → 実装して緑にする
- [x] 1.4 内部テーブル除外フィルタ（`_cf_*` / `sqlite_*`）のユニットテストを書く → 実装して緑にする

## 2. 接続まわりの delta（warnings・prepareStatement 入口）

- [x] 2.1 Connection / Statement / ResultSet の `getWarnings` = null・`clearWarnings` 無操作・閉鎖後の Connection.getWarnings は例外、のテストを書き、実装（change B 修正分の仕様化・閉鎖後挙動の追加）を緑にする
- [x] 2.2 `prepareStatement`（生成キー指定オーバーロード含む）が準備済み文を返し、閉じた接続では例外になるテストを書く → 入口だけ実装（本体は §3）

## 3. PreparedStatement

- [x] 3.1 MockWebServer テストを書く: バインド値がリクエストボディの params として送信される・SQL に値が埋め込まれない・NULL バインド・範囲外番号の例外・未設定実行の拒否（リクエスト 0 件）
- [x] 3.2 パラメータ保持（再実行で再利用）・`clearParameters`・再バインド上書き・SQL 引数付き実行 API の拒否のテストを書く
- [x] 3.3 `D1PreparedStatement` を実装し 3.1–3.2 を緑にする
- [x] 3.4 PreparedStatement バッチのテストを書く: 項目ごとに 1 リクエスト・記録順・`int[]` 写像・途中失敗で成功済み updateCounts 付き `BatchUpdateException`・空バッチは送信なし → 実装して緑にする

## 4. Statement バッチ・生成キー・PRAGMA 横取り

- [x] 4.1 Statement バッチのテストを書く: `;` 連結の 1 リクエスト・`result[]` → `int[]` 写像・失敗時 `BatchUpdateException`（updateCounts 捏造なし）・`clearBatch`・空バッチは送信なし → 実装して緑にする
- [x] 4.2 生成キーのテストを書く: `RETURN_GENERATED_KEYS` 指定時に `meta.last_row_id` が 1 行で返る・未指定時と `last_row_id` 無しは空結果集合・null を返さない → 実装して緑にする
- [x] 4.3 PRAGMA 横取りのテストを書く: 静的応答表にある PRAGMA はリクエスト 0 件で 1 行返る・表に無い PRAGMA（`table_info` 等）は D1 へ送信される → 静的応答表（初期は最小構成）と横取りを実装して緑にする

## 5. DatabaseMetaData

- [x] 5.1 自己申告のテストを書く: `getDriverName()` の規定文字列・ドライバーバージョンが `Driver.getMajorVersion()` と同源・DBMS 名 `Cloudflare D1`・DBMS バージョンは `SELECT sqlite_version()` の接続内キャッシュ（失敗時 `unknown`）→ 実装して緑にする
- [x] 5.2 JDBC パターン（`%` / `_`）→ 正規表現変換の PBT + ユニットテストを書く → 実装して緑にする
- [x] 5.3 `getTables` のテストを書く（sqlite_master 由来の台本・名前順・型フィルタ・パターン・内部テーブル除外）→ 実装して緑にする
- [x] 5.4 `getColumns` / `getPrimaryKeys` のテストを書く（`PRAGMA table_info` 台本・定義順・NULL 許容・アフィニティ → JDBC 型コード対応・複合主キーの KEY_SEQ）→ アフィニティ判定の PBT と併せて実装して緑にする
- [x] 5.5 `getImportedKeys` / `getCrossReference` のテストを書く（`PRAGMA foreign_key_list` 台本・外部キーなしは空・親子の組での絞り込み・識別子クォート経由）→ 実装して緑にする
- [x] 5.6 キャッシュのテストを書く: 同一テーブル 2 回列挙で PRAGMA リクエストが 1 件・同接続の DDL 実行後は再取得される → 実装して緑にする
- [x] 5.7 未対応列挙（`getProcedures` 等、DataGrip が呼びうるもの）が JDBC 規定の列構成の空結果集合を返すテストを書く → 実装して緑にする
- [x] 5.8 `Connection.getMetaData()` が `D1DatabaseMetaData` を返し、閉鎖後は例外になるテストを書く → 配線して緑にする

## 6. 統合テスト（CLOUDFLARE_API_TOKEN がある環境で実行）

- [x] 6.1 `sqlite_master` への SELECT が実 D1 で通ることを検証する統合テストを書く（不可なら design の Open Question 2 に従い代替経路へ切り替えてから先へ進む）
- [x] 6.2 メタデータの統合テスト: `it_` テーブル（外部キー付き）を作成し、getTables / getColumns / getPrimaryKeys / getImportedKeys が実 D1 で期待どおり返る・`_cf_*` が現れないことを検証
- [x] 6.3 PreparedStatement + 生成キーの統合テスト: バインド付き INSERT → `getGeneratedKeys()` → SELECT で読み戻し
- [x] 6.4 バッチの統合テスト: Statement バッチの原子性（途中失敗で先行文が残らない）と PreparedStatement バッチの非原子性（成功済みが残る）を実 D1 で検証
- [x] 6.5 `./gradlew test` をトークンあり環境で全件実行し緑を確認

## 7. CI

- [x] 7.1 `.github/workflows/ci.yml` を作成: JDK 21（Temurin）+ setup-gradle、`./gradlew test` → `./gradlew shadowJar` + relocation 検証。シークレット参照が無いことを確認
- [x] 7.2 トークン無し環境相当で CI と同じコマンド列をローカル実行し、統合テストがスキップされて緑になることを確認（`env -u CLOUDFLARE_API_TOKEN ./gradlew test` 等）
- [x] 7.3 ユーザーへ push を依頼し、GitHub Actions の初回実行が緑になることを確認（完了ゲート前半）

## 8. シードスクリプトと README

- [x] 8.1 `seed.sql` を作成: 冪等（`DROP TABLE IF EXISTS` 起点）・外部キー付き複数テーブル・各種型アフィニティ・日本語文字列。内容はユーザーのレビューを受ける
- [x] 8.2 Gradle タスク `seedD1` を実装（自ドライバー経由で seed.sql を実行・トークン不在時は明示スキップ）し、実 D1 へ投入して確認
- [x] 8.3 README を整備: サポート範囲（JetBrains IDE の Database Tools のみ）・DataGrip 設定手順・バッチ原子性の注意・MIT ライセンス・参考実装への謝辞（コード非転記方針の明記）

## 9. 完了ゲート

- [x] 9.1 `./gradlew shadowJar` + relocation 検証を実行し、配布 JAR をホストから参照できる状態にする
- [x] 9.2 ユーザーに DataGrip 目視確認を依頼: スキーマツリー（テーブル・列・外部キー・`_cf_*` 非表示）・シードデータのグリッド表示と編集。イントロスペクションが `0A000` 等で落ちる場合はログから不足メソッド / PRAGMA を特定して修正し再依頼
- [x] 9.3 目視確認で観察した「グリッド Submit が executeBatch() を使うか」（design Open Question 3）と PRAGMA 静的応答表の最終リストを PLAN.md §7 へ追記
- [x] 9.4 完了ゲート（CI 緑 + DataGrip 目視確認）の充足を確認し、archive の準備として結果をまとめる

## 10. DBMS 自己申告の SQLite への変更（グリッド編集の成立・実験で承認済み）

- [x] 10.1 D1 で SQLite 機能（RETURNING / STRICT / RIGHT JOIN 等）の有無を実測し、矛盾しない固定バージョン値を確定する
- [x] 10.2 `jdbc-database-metadata` delta の自己申告要件を更新する（DBMS 名 = SQLite・固定バージョン・根拠の明記）→ `openspec validate --strict` 緑
- [x] 10.3 実装とテスト更新: `DATABASE_PRODUCT_NAME` = SQLite・固定バージョン。ユニット・統合テストの自己申告アサーションを更新して全緑
- [x] 10.4 バージョン体系を 0.0.x 系へ変更（今回 0.0.3。リリース判断はユーザーが行い、その時点で 0.1.0 へ）。JAR 名の変化で古いビルドの誤使用を防ぐ
- [x] 10.5 README を素のカスタムドライバー手順に戻し（複製方式を削除・User/Password 欄で認証）、SQLite と名乗る理由の説明を追記
- [x] 10.6 design.md / PLAN.md に実験結果と採用判断・バージョン運用を記録し、実験用 JAR を削除して 0.0.3 をビルド

