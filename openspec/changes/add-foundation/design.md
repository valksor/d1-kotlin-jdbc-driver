# Change A: 基盤 — 設計

## Context

リポジトリにはまだソースコードがない（動機は proposal.md、確定済みの前提は PLAN.md §1・§5）。
本 change で Gradle 骨格・JSON コーデック・D1 HTTP クライアントを作り、change B の JDBC 層が
`internal/` パッケージの上に載れる状態にする。要件は 3 つの delta spec
（`json-codec` / `d1-http-client` / `build-distribution`）を正とする。

## Goals / Non-Goals

**Goals:**

- `./gradlew test` がネットワーク・シークレットなしで常時緑になる開発ループの確立
- `./gradlew shadowJar` + relocation 検証タスクが機械的に通る配布パイプライン
- change B が使う内部 API（JSON 値モデル・D1 クエリ結果モデル・クライアント）の形の確定

**Non-Goals:**

- `java.sql.*` 型の公開・実装（例外の SQLException への変換も change B）
- D1 `/raw` エンドポイント・Sessions API・クエリパラメータ設定（PLAN.md §4-4 の将来候補）
- CI 構成（change C）

## Decisions

### D1. ベースパッケージ名 = `dev.thinkami.d1jdbc`【レビュー承認済み 2026-08-11】

作者名はパッケージ名で表現する方針（PLAN.md §4-1）に従い `dev.thinkami.d1jdbc` とする。
relocation 先は `dev.thinkami.d1jdbc.shaded.kotlin`。
検討した代替案は `com.github.thinkami.d1jdbc` / `io.github.thinkami.d1jdbc`
（Maven Central 公開向き）だが、公開予定がないため採らなかった。

### D2. jvmTarget = 21【実機確認済み 2026-08-11】

利用先 IDE（WebStorm、Database Tools 同梱）の実機で
`Runtime version: 21.0.9+10-b1163.94 aarch64` を確認し、JBR 21 で確定
（PLAN.md §1 の見込みどおり。同世代の JetBrains IDE は同じ JBR メジャーを積むため
DataGrip 等でも同値）。Kotlin は最新安定版、Gradle は Wrapper で最新安定版に固定する。
具体バージョンは apply 時に確認して version catalog（`gradle/libs.versions.toml`）に
固定する。

### D3. Shadow プラグイン（com.gradleup.shadow）+ relocation 2 系統

kotlin-stdlib は `org.jetbrains:annotations` を推移的ランタイム依存に持つため、
relocation は `kotlin.**` → `dev.thinkami.d1jdbc.shaded.kotlin.**` に加え、
`org.jetbrains.**` / `org.intellij.**` → `...shaded.org.jetbrains.**` 等の annotations 系も
対象にする。検証タスク（`verifyShadowRelocation`）は shadowJar の後続として JAR エントリを
走査し、`kotlin/`・`org/jetbrains/`・`org/intellij/` で始まる class エントリが 1 つでもあれば
失敗させる（`check` には入れず `shadowJar` にフックする。ユニットテストの常時実行と
配布物検証を分離するため）。

### D4. JSON 値モデル = sealed interface + Long/Double の区別

`Map<String, Any?>` ではなく sealed 階層（object / array / string / number / bool / null）で
表現する。理由: (a) D1 の行値を JDBC の getLong/getDouble/getString に正しく割り当てるには
「整数か実数か」を JSON 段階で保持する必要がある（spec `json-codec` の数値規則）、
(b) `when` の網羅性検査が効く（PLAN.md §5 の sealed class 方針と一貫）。
数値は「小数点・指数なしで Long に収まる → Long / それ以外 → Double」。
パーサは文字列全体を 1 パスで読む再帰下降型。位置情報付きの専用例外を投げる。
代替案（kotlinx.serialization）はランタイム依存追加になるため不可（PLAN.md §1）。

### D5. D1HttpClient は同期 + 結果は sealed、輸送層エラーは例外

JDBC は同期 API なので `HttpClient.send()` を使い、非同期化はしない。
API レベルの結果（HTTP レスポンスを受信し解釈できた場合）は
`成功(rows, meta) / APIエラー(code, message)` の sealed 型で返す。
接続不能・タイムアウト・レスポンス解釈不能は内部例外（リトライ枯渇を表す型を含む）で表現し、
SQLException への変換は change B の責務とする。meta は D1 が返す
`changes` / `last_row_id` / `rows_read` / `rows_written` / `duration` を nullable フィールドで
保持する（フィールド欠落に耐える）。

### D6. リトライ = 固定スケジュールの指数バックオフ + sleep 注入

読み取り専用クエリのみ、429/5xx に対し最大 3 回再試行（PLAN.md §5）。バックオフは
250ms → 500ms → 1000ms を基本とし、テストでは sleep 関数をコンストラクタ注入で
差し替えて実時間を消費しない。429/5xx はレスポンスボディの解釈より先にステータスで
判定する（エラーボディが JSON でなくてもリトライ判定できるように）。

### D7. 読み取り専用判定: WITH 文は本体の DML を検査する【PLAN.md からの軽微な逸脱・レビュー承認済み 2026-08-11】

PLAN.md §5 は「SELECT/EXPLAIN/WITH で始まる文を読み取り専用」とするが、SQLite は
`WITH cte AS (...) DELETE FROM ...` のような CTE 付き DML を許すため、WITH を無条件に
読み取り専用と見なすと**更新文を自動リトライして二重実行する危険**がある。
そこで WITH 始まりの文に限り、文中に INSERT / UPDATE / DELETE / REPLACE キーワードが
現れたら非読み取り専用に倒す（保守的判定。誤って非読み取り専用にしてもリトライが
減るだけで安全側）。キーワード照合は単語境界で行い、文字列リテラル・コメント内は
除外する。SELECT / EXPLAIN 始まりは従来どおり読み取り専用。

### D8. テスト構成

- PBT（kotest-property）: JSON ラウンドトリップ（任意の値 → 書き出し → パース → 一致）、
  エスケープ・サロゲート・境界数値・ネスト深度、SQL 分類器（大文字小文字・コメント・空白の
  バリエーション）。反例が出たら shrink 結果を事例テストに固定化（PLAN.md §6-1）
- 事例テスト（Kotest FunSpec + MockWebServer）: 成功・`errors[]`・429→成功・5xx×4（枯渇）・
  INSERT 非リトライ・認証ヘッダーとリクエストボディの検証・トークン非漏洩
- MockWebServer は OkHttp 系の test 依存としてのみ追加（runtimeClasspath には現れない —
  spec `build-distribution` の依存制約シナリオで機械検証）

## Risks / Trade-offs

- [自作 JSON パーサのバグは全機能に波及する] → PBT のラウンドトリップ性質を最重要テストとし、
  反例を事例テストに固定化して回帰を防ぐ
- [relocation が Kotlin メタデータ（`@Metadata`・`kotlin_builtins` 等）を壊す可能性] →
  ドライバーは Java（JDBC）ホストから呼ばれるためリフレクションベースの Kotlin 機能は
  使わない方針とし、検証タスク + shaded JAR に対するスモーク（JAR を classpath にした
  実行確認は change C の DataGrip 確認で最終担保）で検出する
- [バックオフ値のハードコード] → 将来クエリパラメータ設定（PLAN.md §4-4）で外出しする
  余地を残すが、本 change では定数で十分
- [WITH 文の保守的判定は読み取り専用 CTE クエリのリトライ機会を失う] → 失うのは
  リトライだけで正しさは損なわない。許容する（D7）

## Open Questions

- バックオフへのジッター付与と `Retry-After` ヘッダーの尊重: 挙動仕様を変えずに後から
  追加できるため本 change では見送り（必要になったら change C 以降で検討）
- Kotest / MockWebServer / Kotlin / Gradle の具体バージョン: apply 時の最新安定版を
  version catalog に固定（specs には影響しない）
