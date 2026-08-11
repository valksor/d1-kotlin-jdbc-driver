# d1-http-client 差分スペック

## Purpose

Cloudflare D1 HTTP API に対して SQL クエリを送信し、成功／エラーを型で区別された
結果として返す HTTP クライアント層の挙動（リクエスト構築・認証・リトライ・エラー分類）を
定義する。JDBC 層（change B 以降）はこの層だけを通じて D1 と通信する。

## ADDED Requirements

### Requirement: クエリリクエストの構築

クライアントは SQL 文とバインドパラメータ列を受け取り、
`{baseUrl}/client/v4/accounts/{account_id}/d1/database/{database_id}/query` へ
HTTP POST を送信しなければならない（MUST）。リクエストは
`Authorization: Bearer <API トークン>` ヘッダーと `Content-Type: application/json` を持ち、
ボディは SQL 文とパラメータを含む JSON でなければならない（MUST）。
クライアントは `/accounts/` 配下以外の Cloudflare API エンドポイント
（`/user/*` 系を含む）を呼んではならない（MUST NOT）（PLAN.md §4-3）。

#### Scenario: SQL とパラメータの送信

- **WHEN** SQL `SELECT * FROM t WHERE id = ?` とパラメータ `[1]` でクエリを実行する
- **THEN** 上記エンドポイントへ、Bearer 認証ヘッダー付きで、SQL とパラメータを含む JSON ボディの POST が 1 回送信される

### Requirement: 成功レスポンスのモデル化

クライアントは D1 API の成功レスポンス（HTTP 200 かつ `success: true`）から、
行データ（`result[].results`）と実行メタデータ（`meta` の `changes` /
`last_row_id` / `rows_read` / `rows_written` 等）を取り出し、成功を表す結果として
返さなければならない（MUST）。行の値の型（整数・実数・文字列・null）は
JSON 上の型を保って公開しなければならない（MUST）。

#### Scenario: SELECT の成功

- **WHEN** D1 が 2 行の結果と meta を含む成功レスポンスを返す
- **THEN** 呼び出し側は 2 行分の列名→値のデータと meta の各フィールドを成功結果として受け取る

### Requirement: API エラーのモデル化

クライアントは D1 API のエラーレスポンス（`success: false` または HTTP 4xx で
`errors[]` を含む）を、エラーコードとメッセージを保持した失敗を表す結果として
返さなければならない（MUST）。成功と失敗は型レベルで区別され、呼び出し側が
分岐の網羅性を静的に検査できなければならない（MUST）。

#### Scenario: SQL 構文エラー

- **WHEN** D1 が `errors: [{"code": 7500, "message": "..."}]` を含むエラーレスポンスを返す
- **THEN** 呼び出し側はコード 7500 とメッセージを保持した失敗結果を受け取り、成功結果と型で区別できる

#### Scenario: 解釈できないレスポンス

- **WHEN** D1 API の応答ボディが JSON として不正、または期待した構造でない
- **THEN** 呼び出し側は原因が分かる失敗（例外またはエラー結果）を受け取り、静かに空結果扱いにならない

### Requirement: 読み取り専用クエリの判定

クライアントは SQL 文の最初の意味のあるキーワードにより読み取り専用クエリを
判定しなければならない（MUST）。SELECT / EXPLAIN / WITH で始まる文は読み取り専用、
それ以外は非読み取り専用とする。判定は大文字小文字を区別せず、先頭の空白・
SQL コメント（`--` 行コメントと `/* */` ブロックコメント）を読み飛ばさなければ
ならない（MUST）。

#### Scenario: コメント付き SELECT

- **WHEN** `/* hint */ -- note\n  select 1` を判定する
- **THEN** 読み取り専用と判定される

#### Scenario: 更新系文

- **WHEN** `INSERT INTO t VALUES (1)` および `UPDATE t SET a=1` を判定する
- **THEN** いずれも非読み取り専用と判定される

### Requirement: 読み取り専用クエリのリトライ

クライアントは読み取り専用クエリが HTTP 429 または 5xx で失敗したとき、
指数バックオフを挟んで最大 3 回まで再試行しなければならない（MUST）。
非読み取り専用クエリは HTTP ステータスによらず再試行してはならない（MUST NOT）
（二重実行防止。PLAN.md §5）。リトライ上限まで失敗した場合は、リトライ枯渇と
分かる失敗を呼び出し側へ返さなければならない（MUST）。

#### Scenario: 429 後に成功する SELECT

- **WHEN** SELECT の実行で D1 が 1 回目 429、2 回目 200（成功）を返す
- **THEN** クライアントは自動で再試行し、呼び出し側は成功結果を受け取る（送信は計 2 回）

#### Scenario: リトライ枯渇

- **WHEN** SELECT の実行で D1 が 4 回連続（初回 + リトライ 3 回）5xx を返す
- **THEN** 送信は計 4 回で打ち切られ、リトライ枯渇を表す失敗が返る

#### Scenario: INSERT はリトライしない

- **WHEN** INSERT の実行で D1 が 503 を返す
- **THEN** 再送信は行われず（送信は計 1 回）、失敗が返る

### Requirement: baseUrl の注入

クライアントの接続先ベース URL は生成時に注入可能でなければならず（MUST）、
デフォルトは `https://api.cloudflare.com` でなければならない（MUST）。
これによりモックサーバーに対するユニットテストが可能になる（PLAN.md §4-5）。

#### Scenario: モックサーバーへの向き先変更

- **WHEN** baseUrl にローカルのモックサーバー URL を指定してクライアントを生成する
- **THEN** すべてのリクエストがそのモックサーバーへ送信される

### Requirement: シークレットの非漏洩

クライアントは API トークンを、例外メッセージ・toString 出力・ログのいずれにも
含めてはならない（MUST NOT）。

#### Scenario: 認証失敗時の例外

- **WHEN** 不正なトークンでリクエストし、失敗結果や例外を文字列化する
- **THEN** その文字列にトークン値が含まれない
