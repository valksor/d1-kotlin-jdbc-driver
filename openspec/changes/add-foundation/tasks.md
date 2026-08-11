# Change A: 基盤 — タスク

## 1. Gradle 骨格

- [x] 1.1 DataGrip の JBR バージョンを確認し jvmTarget を確定する（design D2。恐らく 21。確認結果を design.md に追記）
- [x] 1.2 Gradle Wrapper を導入し `settings.gradle.kts` / `build.gradle.kts` / `gradle/libs.versions.toml` を作成する（`rootProject.name = "d1-kotlin-jdbc"`（PLAN.md §1 名前の方針・JAR 名の元）、Kotlin/JVM プラグイン + 確定した jvmTarget。コンテナに gradle 本体は無いため、Wrapper 生成は services.gradle.org から配布 zip を一時取得・展開して `gradle wrapper` を実行する（取得先は到達可能なことを確認済み）。検証: `./gradlew help` が成功）
- [x] 1.3 テスト依存（Kotest FunSpec / kotest-property / MockWebServer）を version catalog に追加し、サンプルテスト 1 件で `./gradlew test` が緑になることを確認する
- [x] 1.4 ベースパッケージ `dev.thinkami.d1jdbc`（レビュー結果で確定した名前）のディレクトリ骨格 `src/main/kotlin/.../internal/` を作成する

## 2. JSON コーデック（spec: json-codec）

- [x] 2.1 事例テストを先に書く: パース（D1 レスポンス形状・エスケープ・サロゲート・数値境界・ネスト 100 段）と不正入力（途中切れ・末尾ゴミ）の失敗ケース（検証: この時点では `./gradlew test` が赤）
- [x] 2.2 JSON 値の sealed モデルと再帰下降パーサを実装する（Long/Double 規則・位置情報付き例外。検証: 2.1 のテストが緑）
- [x] 2.3 ライタを実装する（`"` `\` 制御文字のエスケープ。検証: 書き出しの事例テストが緑）
- [x] 2.4 PBT を追加する: 任意の値のラウンドトリップ（書き出し→パース→一致）、文字列エスケープ・数値境界のジェネレータ（検証: `./gradlew test` 緑。反例が出た場合は shrink 結果を事例テストに固定化）

## 3. SQL 分類器（spec: d1-http-client の読み取り専用判定）

- [x] 3.1 事例テストを先に書く: コメント・空白・大文字小文字のバリエーション、SELECT/EXPLAIN/WITH、CTE 付き DML（`WITH ... DELETE` 等）、更新系文
- [x] 3.2 分類器を実装する（design D7 の保守的判定。検証: 3.1 のテストが緑）
- [x] 3.3 PBT を追加する: キーワード・空白・コメントを組み合わせた生成入力で判定が安定していること（検証: `./gradlew test` 緑）

## 4. D1HttpClient（spec: d1-http-client）

- [x] 4.1 MockWebServer による事例テストを先に書く: リクエスト構築（URL パス・Bearer ヘッダー・JSON ボディ）、成功レスポンスの rows/meta、`errors[]`、解釈不能レスポンス、429→成功（送信 2 回）、5xx×4 で枯渇（送信 4 回）、INSERT 非リトライ（送信 1 回）、失敗の文字列化にトークンが含まれないこと
- [x] 4.2 D1 クエリ結果の sealed モデル（成功/API エラー）と内部例外型（リトライ枯渇含む）を実装する
- [x] 4.3 D1HttpClient 本体を実装する（同期 send・baseUrl 注入・sleep 注入・指数バックオフリトライ。検証: 4.1 のテストがすべて緑）

## 5. shaded JAR と relocation（spec: build-distribution）

- [x] 5.1 Shadow プラグインを導入し relocation（`kotlin.**` / `org.jetbrains.**` / `org.intellij.**` → `dev.thinkami.d1jdbc.shaded.**`）を設定する（検証: `./gradlew shadowJar` で `build/libs/*-all.jar` が生成される）
- [x] 5.2 relocation 検証タスク `verifyShadowRelocation` を実装し shadowJar にフックする（検証: `./gradlew shadowJar` 緑。relocation 設定を一時的に外すと失敗することも確認して戻す）
- [x] 5.3 runtimeClasspath が kotlin-stdlib とその推移的依存のみであることを検証するテストまたはタスクを追加する（検証: 該当タスク/テストが緑。MockWebServer 等が runtime に混入していないこと）

## 6. 完了ゲート（PLAN.md §3 change A）

- [x] 6.1 `./gradlew test` 全緑（ネットワーク・シークレット環境変数なしで実行して確認）
- [x] 6.2 `./gradlew shadowJar` 緑 + JAR エントリ一覧を目視し `kotlin/` 直下クラスが無いことを確認
- [x] 6.3 `openspec validate add-foundation --strict` が通ることを確認し、変更一式をコミットする
