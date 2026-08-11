# Change A: 基盤（Gradle 骨格 + JSON パーサ + D1HttpClient）

## Why

Cloudflare D1 向け Kotlin JDBC ドライバー（PLAN.md §1）の最初の change。
JDBC 層（change B/C）を実装する前に、その土台となる 3 点 —
ビルド・配布の骨格、D1 レスポンス特化の自作 JSON パーサ、リトライ付き HTTP クライアント —
を確立し、「ユニットテスト + PBT が常時回る」状態を作る（PLAN.md §3 change A）。

## What Changes

- Gradle プロジェクト骨格の新規作成
  - Gradle Kotlin DSL + Wrapper、Kotlin/JVM プラグイン、jvmTarget 確定（PLAN.md §1・§7。
    DataGrip の JBR を確認して決定、恐らく 21）
  - Shadow プラグインによる shaded JAR 生成と kotlin-stdlib の relocation
    （`<自パッケージ>.shaded.kotlin`）、および relocation を検証する Gradle タスク
  - テスト基盤: Kotest（FunSpec）+ kotest-property + MockWebServer（ゼロ依存制約の対象外）
- 自作の最小 JSON パーサ/ライタ `internal/Json.kt` の新規実装（D1 レスポンス構造特化。
  PLAN.md §1「JSON」）
- `internal/D1HttpClient.kt` の新規実装: `java.net.http.HttpClient` ラッパー。
  D1 の `/accounts/` 配下 query エンドポイント呼び出し、成功/エラーの sealed class モデル、
  読み取り専用クエリのみ 429/5xx で指数バックオフ最大 3 回のリトライ（PLAN.md §5）
- リトライ判定に必要な SQL 分類器（読み取り専用判定: SELECT/EXPLAIN/WITH）の新規実装

### Non-goals（スコープ外）

- JDBC インターフェース実装（Driver / Connection / Statement / ResultSet）→ change B
- JDBC URL のパース・検証 → change B（URL 仕様の design 確定も change B）
- DatabaseMetaData / PreparedStatement / バッチ / 生成キー / PRAGMA 横取り / CI → change C
- 統合テスト（実 D1 への接続）→ change B 以降。本 change はネットワーク不要の
  ユニットテスト + PBT のみ
- DataGrip での動作確認 → change C の完了ゲート

## Capabilities

### New Capabilities

- `json-codec`: D1 レスポンス構造に特化した自作 JSON パーサ/ライタの挙動
  （パース対象の値域、エスケープ・Unicode・数値の扱い、ラウンドトリップ性質、
  不正入力時のエラー）
- `d1-http-client`: D1 HTTP API クライアントの挙動（リクエスト構築、認証ヘッダー、
  成功/`errors[]` レスポンスのモデル化、読み取り専用クエリの判定と
  429/5xx 指数バックオフリトライ、baseUrl 注入）
- `build-distribution`: 配布物の要件（shaded JAR 1 つ、kotlin-stdlib の relocation、
  ランタイム依存 = kotlin-stdlib のみ、relocation の機械検証）

### Modified Capabilities

なし（初回 change のため既存 spec なし）。

## Impact

- 新規ファイル: `build.gradle.kts` / `settings.gradle.kts` / `gradle/`（Wrapper）/
  `src/main/kotlin/<自パッケージ>/internal/{Json,D1HttpClient}.kt` / 対応するテストコード
- 依存関係: ランタイムは kotlin-stdlib のみ（PLAN.md §1）。テスト依存として
  Kotest / kotest-property / MockWebServer、ビルドプラグインとして Shadow を追加
- 既存コードへの影響: なし（リポジトリ初のソースコード）
- シークレット: 本 change では不使用（ネットワーク不要のテストのみ）
