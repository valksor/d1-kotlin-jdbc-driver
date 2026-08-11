## ADDED Requirements

### Requirement: ServiceLoader 登録ファイルの同梱

配布物（shaded JAR）は `META-INF/services/java.sql.Driver` を含み、その内容が
本ドライバーの `java.sql.Driver` 実装クラスの完全修飾名でなければならない（MUST）。
shaded JAR の生成（relocation・マージ処理）によってこのファイルが失われたり、
relocate によってクラス名が実体と食い違ったりしてはならない（MUST NOT）。

#### Scenario: JAR 内の登録ファイル

- **WHEN** shaded JAR を生成し `META-INF/services/java.sql.Driver` の内容を確認する
- **THEN** ファイルが存在し、記載された完全修飾名のクラスが同じ JAR 内に存在する

#### Scenario: JAR からのドライバー発見

- **WHEN** shaded JAR のみを classpath に置き、ServiceLoader で `java.sql.Driver` を列挙する
- **THEN** 本ドライバーが 1 件発見される

## MODIFIED Requirements

### Requirement: ネットワーク不要のテスト実行

ユニットテストとプロパティベーステストは、外部ネットワークアクセスや
シークレット（環境変数）なしで常時実行できなければならない（MUST）
（依存取得済みの環境における話であり、初回の依存ダウンロードは対象外）。
実 D1 に接続する統合テストは、接続情報の環境変数（`CLOUDFLARE_API_TOKEN`）の
有無によって自動的に有効・無効が切り替わらなければならない（MUST）。
環境変数が無い環境で統合テストが失敗してビルドを赤にしてはならない（MUST NOT）。

#### Scenario: オフラインでのテスト実行

- **WHEN** Cloudflare の接続情報（環境変数）が無い環境でテストタスクを実行する
- **THEN** すべてのユニットテスト・プロパティベーステストが実行され、統合テストはスキップされてタスクは成功する

#### Scenario: 接続情報がある環境でのテスト実行

- **WHEN** Cloudflare の接続情報が設定された環境でテストタスクを実行する
- **THEN** 統合テストも実行される
