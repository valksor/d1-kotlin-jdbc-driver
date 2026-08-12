# jdbc-database-metadata delta

## Purpose

JetBrains IDE のイントロスペクションが必要とする `DatabaseMetaData` の外部挙動 —
ドライバー / DBMS の自己申告、テーブル・列・主キー・外部キーの列挙、内部テーブルの除外、
スキーマ変更への追随 — を定義する。

## ADDED Requirements

### Requirement: ドライバーと DBMS の自己申告

メタデータはドライバー名として `Cloudflare D1 JDBC Driver for JetBrains IDEs` を
返さなければならない（MUST）（実体が D1 であることとサポート範囲の自己申告は
ドライバー名が担う。PLAN.md §1・§5）。ドライバーバージョンは配布物のバージョンと
一致する空でない文字列を返さなければならない（MUST）。

DBMS 名（database product name）は **`SQLite`** を返さなければならない（MUST）。
JetBrains IDE はドライバー設定の Dialect ではなく、実行時に申告される DBMS 名で
データエディタの DML 生成方言を決めるため（DataGrip 実機で確認・2026-08-12。
`SQLite` 以外だと汎用方言の `AS` 無しテーブル別名付き UPDATE が生成され、
D1 が構文エラーで拒否してグリッド編集が成立しない）。D1 の実体は SQLite であり、
この申告は SQL 文法互換性の宣言として実態と一致する。

DBMS バージョンは、D1 で実測した SQLite 機能の有無と矛盾しない固定値を
返さなければならない（MUST）（D1 は `sqlite_version()` を `SQLITE_AUTH` で拒否するため
実行時取得はできない。2026-08-12 の実測では 3.45 の機能（`jsonb` 等）までが利用可能で、
3.48 の機能は利用できない → `3.45.1` を申告する）。null・空文字を返してはならない
（MUST NOT）。読み取り専用かの問い合わせ（`isReadOnly`）は false を
返さなければならない（MUST）。

#### Scenario: ドライバー名の取得

- **WHEN** 接続からメタデータを取得し、ドライバー名を問い合わせる
- **THEN** `Cloudflare D1 JDBC Driver for JetBrains IDEs` が返る

#### Scenario: DBMS 名の取得

- **WHEN** メタデータに DBMS 名とバージョンを問い合わせる
- **THEN** `SQLite` と、実測に基づく固定バージョンが返り、問い合わせのためのリクエストは送信されない

### Requirement: 単一スキーマ main の申告

メタデータはスキーマの列挙（`getSchemas`）で、SQLite の主データベース名に合わせた
単一のスキーマ `main` をちょうど 1 件返さなければならない（MUST）。カタログの列挙は
空を返さなければならない（MUST）。テーブル・列・キーの列挙が返す行のスキーマ列
（`TABLE_SCHEM` 等）も `main` でなければならない（MUST）。

名前空間を 1 つも申告しない場合、JDBC ホストはテーブルをぶら下げるノードを作れず、
スキーマツリーが空になる（DataGrip 実機で確認）。スキーマの検索パターン引数は
`main` に照合しなければならない（MUST）。ただし null と空文字は一致とみなしてよい
（厳密な JDBC 解釈より、ツリーが空になる事故の回避を優先する）。

#### Scenario: スキーマの列挙

- **WHEN** スキーマを列挙する
- **THEN** `TABLE_SCHEM` が `main` の 1 行だけが返る

#### Scenario: テーブル行のスキーマ列

- **WHEN** テーブルを列挙する
- **THEN** すべての行の `TABLE_SCHEM` が `main` になる

#### Scenario: 一致しないスキーマパターン

- **WHEN** スキーマパターン `other` でテーブルを列挙する
- **THEN** 空の結果集合が返る

### Requirement: テーブルの列挙

メタデータのテーブル列挙（`getTables`）は、接続先データベースに存在する
ユーザーテーブルとビューを、JDBC の規定する列構成（`TABLE_CAT` / `TABLE_SCHEM` /
`TABLE_NAME` / `TABLE_TYPE` 等）の結果集合として返さなければならない（MUST）。
テーブル名パターンは JDBC の規定どおり `%`（任意長）と `_`（1 文字）の
ワイルドカードとして解釈しなければならず（MUST）、null は全件と
みなさなければならない（MUST）。型フィルタ（`types`）が与えられた場合は
該当する種別のみを返さなければならない（MUST）。結果は `TABLE_NAME` 順で
返さなければならない（MUST）。

#### Scenario: 全テーブルの列挙

- **WHEN** テーブル `users` / `orders` とビュー `v_summary` がある状態で、パターン null・型フィルタ null で列挙する
- **THEN** 3 件がテーブル名順で返り、`TABLE_TYPE` はそれぞれ `TABLE` / `TABLE` / `VIEW` になる

#### Scenario: 名前パターンによる絞り込み

- **WHEN** テーブル `users` / `orders` がある状態でパターン `us%` を与える
- **THEN** `users` のみが返る

### Requirement: 内部テーブルの除外

Cloudflare D1 の内部テーブル（`_cf_` で始まるもの）と SQLite の内部テーブル
（`sqlite_` で始まるもの）は、テーブル列挙をはじめとするメタデータ列挙に
現れてはならない（MUST NOT）（PLAN.md §5 の観点 3）。

#### Scenario: 内部テーブルが列挙に現れない

- **WHEN** データベースに `_cf_KV` と `sqlite_sequence` とユーザーテーブル `users` がある状態で全件列挙する
- **THEN** `users` のみが返る

### Requirement: 列の列挙

メタデータの列の列挙（`getColumns`）は、対象テーブルの各列について列名・
型名・JDBC 型コード・NULL 許容・デフォルト値・定義順（`ORDINAL_POSITION`、1 始まり）を
JDBC の規定する列構成で返さなければならない（MUST）。JDBC 型コードは SQLite の
型アフィニティに基づいて対応付けなければならない（MUST）
（INTEGER 系 → 整数型、REAL 系 → 浮動小数点型、TEXT 系 → 文字列型、
BLOB → バイナリ型、型無し・その他 → 汎用型）。

#### Scenario: 列情報の取得

- **WHEN** `CREATE TABLE t (id INTEGER PRIMARY KEY, name TEXT NOT NULL, score REAL)` のテーブルに対して列を列挙する
- **THEN** 3 列が定義順で返り、`name` の NULL 許容は「不可」、各列の JDBC 型コードはアフィニティに対応した値になる

### Requirement: 主キーの列挙

メタデータの主キー列挙（`getPrimaryKeys`）は、対象テーブルの主キー列を
JDBC の規定する列構成（`COLUMN_NAME` / `KEY_SEQ` 等）で返さなければならない（MUST）。
複合主キーは列ごとに 1 行とし、`KEY_SEQ` でキー内の順序を表さなければならない（MUST）。

#### Scenario: 複合主キー

- **WHEN** 2 列の複合主キーを持つテーブルに対して主キーを列挙する
- **THEN** 2 行が返り、`KEY_SEQ` がキー定義順に 1、2 となる

### Requirement: 外部キーの列挙

メタデータの外部キー列挙（`getImportedKeys` / `getCrossReference`）は、
対象テーブルが参照する外部キーを JDBC の規定する列構成（参照元・参照先の
テーブル名と列名、`KEY_SEQ` 等）で返さなければならない（MUST）
（PLAN.md §5 の観点 4）。外部キーを持たないテーブルでは空の結果集合を
返さなければならない（MUST）。`getCrossReference` は指定された親子テーブルの
組に該当する外部キーのみを返さなければならない（MUST）。

#### Scenario: 外部キーの取得

- **WHEN** `orders.user_id` が `users.id` を参照する状態で `orders` の getImportedKeys を呼ぶ
- **THEN** 参照元 `orders.user_id`・参照先 `users.id` を表す 1 行が返る

#### Scenario: 外部キーなし

- **WHEN** 外部キーを持たないテーブルで getImportedKeys を呼ぶ
- **THEN** 空の結果集合が返る

### Requirement: メタデータ取得時の識別子の安全な扱い

メタデータ列挙の内部でテーブル名等の識別子を SQL（PRAGMA 等）に埋め込む場合、
識別子として適切にクォートしなければならない（MUST）（PLAN.md §5 の観点 6）。
引用符や記号を含むテーブル名を与えられても、別の SQL として解釈されるような
組み立てをしてはならない（MUST NOT）。

#### Scenario: 記号を含むテーブル名

- **WHEN** `weird"name` のような引用符を含むテーブル名で列を列挙する
- **THEN** その名前のテーブルへの問い合わせとして扱われ、SQL の構造が壊れたり別の文が実行されたりしない

### Requirement: スキーマ変更への追随

同じ接続で DDL（CREATE / ALTER / DROP）を実行した後のメタデータ列挙は、
変更後のスキーマを反映しなければならない（MUST）（列情報等を内部で
キャッシュする場合でも、DDL 実行後に古い結果を返してはならない。
PLAN.md §5 の観点 5）。

#### Scenario: DDL 後の列挙

- **WHEN** 列の列挙を行った後、同じ接続で `ALTER TABLE t ADD COLUMN extra TEXT` を実行し、再び列を列挙する
- **THEN** 2 回目の列挙には `extra` 列が含まれる

### Requirement: イントロスペクションを妨げない未対応列挙

JetBrains IDE がイントロスペクション中に呼ぶ可能性のある、本ドライバーが
対応しない列挙系メソッド（プロシージャ・UDT 等、D1 に概念が存在しないもの）は、
例外を投げる代わりに空の結果集合を返してよい。空を返す場合、結果集合は
JDBC の規定する列構成を持たなければならない（MUST）。

#### Scenario: プロシージャの列挙

- **WHEN** プロシージャの列挙（`getProcedures`）を呼ぶ
- **THEN** 例外は投げられず、空の結果集合が返る
