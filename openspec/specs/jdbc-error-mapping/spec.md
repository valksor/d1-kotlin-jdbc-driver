# jdbc-error-mapping スペック

## Purpose

D1 クライアント層の失敗（API の `errors[]`、接続不能、応答解釈不能、リトライ枯渇）を
JDBC の例外へ変換する規則 — 例外サブクラス・SQLState・ベンダーコード・原因の連鎖・
メッセージに含めてよい情報 — と、未実装 JDBC メソッドの振る舞いを定義する。

## Requirements

### Requirement: 失敗の種類に応じた例外サブクラスと SQLState

JDBC 層は失敗の原因ごとに、以下の例外サブクラスと SQLState を用いなければならない（MUST）
（PLAN.md §4-6）。

| 原因 | 例外サブクラス | SQLState |
| --- | --- | --- |
| JDBC URL・接続設定の形式不正 | `SQLNonTransientConnectionException` | `08001` |
| 認証・認可の失敗 | `SQLInvalidAuthorizationSpecException` | `28000` |
| SQL の構文・意味エラー | `SQLSyntaxErrorException` | `42000` |
| リトライ枯渇・接続不能・サーバーエラー | `SQLTransientConnectionException` | `08006` |
| 応答を D1 API の結果として解釈できない | `SQLNonTransientConnectionException` | `08000` |
| 未実装の JDBC 機能 | `SQLFeatureNotSupportedException` | `0A000` |

上記のいずれにも当てはまらない失敗は、汎用の `SQLException` として投げてよい。

#### Scenario: 認証失敗

- **WHEN** D1 が認証エラーを返す状態でクエリを実行する
- **THEN** `SQLInvalidAuthorizationSpecException` が SQLState `28000` で投げられる

#### Scenario: SQL 構文エラー

- **WHEN** D1 が SQL の構文エラーを表す `errors[]` を返す状態でクエリを実行する
- **THEN** `SQLSyntaxErrorException` が SQLState `42000` で投げられる

#### Scenario: リトライ枯渇

- **WHEN** SELECT に対して D1 が 5xx を返し続け、リトライ上限に達する
- **THEN** `SQLTransientConnectionException` が SQLState `08006` で投げられる

#### Scenario: 接続不能

- **WHEN** 到達できないベース URL に対してクエリを実行する
- **THEN** `SQLTransientConnectionException` が SQLState `08006` で投げられる

#### Scenario: 解釈できない応答

- **WHEN** D1 API の応答が JSON として不正な状態でクエリを実行する
- **THEN** `SQLNonTransientConnectionException` が SQLState `08000` で投げられ、静かに空結果として扱われない

#### Scenario: URL 形式不正

- **WHEN** database_id が UUID でない JDBC URL で接続する
- **THEN** `SQLNonTransientConnectionException` が SQLState `08001` で投げられる

### Requirement: D1 のエラー情報の保持

D1 API が `errors[]` でエラーコードを返した場合、JDBC 層はそのコードを例外の
ベンダーコードとして保持しなければならない（MUST）。また D1 が返したエラーメッセージを
例外メッセージに含めなければならない（MUST）。D1 が複数のエラーを返した場合も、
最初のエラーだけを黙って捨ててはならず、すべてのメッセージが利用者に届かなければ
ならない（MUST）。内部例外を変換する場合は、元の例外を原因（cause）として
連鎖させなければならない（MUST）。

#### Scenario: ベンダーコードの伝播

- **WHEN** D1 が `errors: [{"code": 7500, "message": "..."}]` を返す状態でクエリを実行する
- **THEN** 投げられた例外のベンダーコードは 7500 で、メッセージに D1 のメッセージが含まれる

#### Scenario: 複数エラー

- **WHEN** D1 が 2 件の `errors[]` を返す
- **THEN** 例外から 2 件分のメッセージが読み取れる

#### Scenario: 原因の連鎖

- **WHEN** 接続不能により内部例外が発生する
- **THEN** 投げられた JDBC 例外の原因（cause）に元の内部例外が設定されている

### Requirement: 未実装 JDBC メソッドの振る舞い

本 change でサポートしない JDBC メソッドは、呼び出されたときに
`SQLFeatureNotSupportedException`（SQLState `0A000`）を投げなければならない（MUST）。
未実装メソッドが黙って null・0・空の結果を返してはならない（MUST NOT）。
例外メッセージには、どの機能が未サポートかを利用者が特定できる情報を
含めなければならない（MUST）。

#### Scenario: 未実装メソッドの呼び出し

- **WHEN** 本 change でサポートしない JDBC メソッド（例: スクロール可能な結果集合の生成）を呼ぶ
- **THEN** `SQLFeatureNotSupportedException` が SQLState `0A000` で投げられ、メッセージから対象の機能が分かる

### Requirement: 例外メッセージのシークレット非漏洩

JDBC 層が生成する例外メッセージ、および接続・文・結果集合の文字列表現には、
API トークンを含めてはならない（MUST NOT）。D1 API の応答ボディをそのまま
例外メッセージへ転記してはならない（MUST NOT）（ボディにシークレットが
載りうるため）。

#### Scenario: 認証失敗時のメッセージ

- **WHEN** 不正なトークンで接続し、投げられた例外のスタックトレースを文字列化する
- **THEN** その文字列にトークン値が含まれない

#### Scenario: 接続オブジェクトの文字列化

- **WHEN** 接続・文・結果集合を文字列化する
- **THEN** いずれの文字列にもトークン値が含まれない
