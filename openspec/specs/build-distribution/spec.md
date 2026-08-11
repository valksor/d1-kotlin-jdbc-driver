# build-distribution スペック

## Purpose

ドライバーの配布物（shaded JAR 1 つ）が満たすべき要件 — ランタイム依存の制約、
kotlin-stdlib の relocation、その機械検証 — を定義する。DataGrip 等の Kotlin 製ホストに
Custom JAR として読み込まれても stdlib 衝突を起こさないことを保証する。

## Requirements

### Requirement: ランタイム依存の制約

ドライバーのランタイム依存は kotlin-stdlib のみでなければならない（MUST）。
それ以外のランタイム依存を追加してはならない（MUST NOT）。テスト依存と
ビルド時プラグインはこの制約の対象外とする（PLAN.md §1）。

#### Scenario: 依存関係の確認

- **WHEN** ビルドのランタイム依存解決結果（runtimeClasspath）を確認する
- **THEN** kotlin-stdlib（およびその同梱物）以外のアーティファクトが含まれない

### Requirement: shaded JAR の生成と relocation

ビルドは単一の shaded JAR を生成できなければならない（MUST）。JAR には
ドライバー本体と kotlin-stdlib が同梱され、kotlin-stdlib のクラスは
ドライバー自身のパッケージ配下（`<自パッケージ>.shaded.kotlin`）へ relocate
されていなければならない（MUST）。JAR 内に `kotlin/` 直下のクラスが
残っていてはならない（MUST NOT）（PLAN.md §1）。

#### Scenario: shaded JAR の内容

- **WHEN** shaded JAR を生成し、エントリ一覧を確認する
- **THEN** ドライバーのクラスと `<自パッケージ>/shaded/kotlin/` 配下のクラスが存在し、`kotlin/` で始まるクラスエントリは存在しない

#### Scenario: ホストからの参照

- **WHEN** shaded JAR を生成する
- **THEN** 生成物はリポジトリ内の `build/libs/` に単一の JAR として置かれ、ホスト側（DataGrip）からファイルとして参照できる

### Requirement: relocation の機械検証

ビルドは relocation の成否を機械的に検証するタスクを提供しなければならない（MUST）。
検証は shaded JAR のエントリを走査し、relocate 漏れ（`kotlin/` 直下のクラス等）を
検出したらビルドを失敗させなければならない（MUST）。

#### Scenario: relocate 漏れの検出

- **WHEN** relocation 設定が壊れた状態で検証タスクを実行する
- **THEN** タスクは失敗し、問題のエントリが報告される

#### Scenario: 正常時の通過

- **WHEN** 正しく relocate された shaded JAR に対して検証タスクを実行する
- **THEN** タスクは成功する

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
