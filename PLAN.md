# Cloudflare D1 向け Kotlin JDBC ドライバー 実装計画

計画セッション（2026-08-11）で確定した内容の集約。実装セッションはこのドキュメントを起点とし、
恒常的な規約は `openspec/project.md` へ、実装単位の設計は各 change の proposal/design.md へ移していく。

## 1. プロジェクトの目的と基本方針

Cloudflare D1 の HTTP API を JDBC インターフェースに変換する Kotlin 製ドライバーを新規実装する。
主要ターゲットは DataGrip（JetBrains IDE）からの利用。shaded JAR 1 つで完結する配布形態とする。

### 確定事項

| 項目 | 決定 |
| --- | --- |
| ライセンス | MIT |
| 実装言語 | Kotlin（JVM） |
| ビルド | Gradle Kotlin DSL + Wrapper |
| ランタイム依存 | kotlin-stdlib のみ（shaded JAR に relocate して同梱） |
| HTTP | JDK 標準 `java.net.http.HttpClient` |
| JSON | 自作の最小 JSON パーサ/ライタ（D1 レスポンス構造特化） |
| jvmTarget | DataGrip の JBR が許容する範囲でできるだけ新しいバージョン。実装時に JBR バージョンを確認して確定（恐らく 21）。古い JVM への互換対応（11 等）はしない |
| kotlin-stdlib relocation | 入れる（`<自パッケージ>.shaded.kotlin` へ）。DataGrip 等 Kotlin 製ホストとの stdlib 衝突予防 |
| 統合テスト用 D1 | データベース名 `d1-jdbc-driver-test`（統合テスト専用 Cloudflare アカウント内に作成済み） |
| 開発プロセス | OpenSpec（Fission-AI/openspec）によるスペック駆動 |
| サポート範囲 | JetBrains IDE の Database Tools（DataGrip、IntelliJ IDEA Ultimate 等）からの利用のみをサポート対象とする。アプリケーション組み込み等、他の JDBC ホストでの動作は保証しない。Cloudflare Workers は Java 実行環境を持たないため利用経路として考慮しない（2026-08 調査済み） |
| 名前の方針 | リポジトリ名・成果物名は `d1-kotlin-jdbc-driver`（2026-08-12 改名。`rootProject.name` に設定し JAR 名の元とする）。サポート範囲は名前ではなく README と `getDriverName()` で明示する。ローカルフォルダは `/workspaces/d1-kotlin-jdbc` のまま（devcontainer の volume / SSH 設定を維持するため） |
| バージョン運用 | リリースまでは **0.0.x 系**を検証ビルドごとに単調増加させる（同名 JAR の差し替えは DataGrip に反映されないことがあるため、番号 = JAR 名を毎回変えて古いビルドの誤使用を防ぐ）。**リリース可能かの判断はユーザーが行い、その時点で 0.1.0 に引き上げる**（2026-08-12 決定。初期の 0.1/0.2 はリリース前の作業番号で欠番扱い） |

### 「ゼロ依存」の定義

ランタイム依存 = kotlin-stdlib のみ。テスト依存（Kotest / kotest-property / MockWebServer 等）と
ビルド時プラグイン（Shadow 等）は対象外で、効率優先で自由に選ぶ。

### コード非転記ルール（最重要・無条件）

`reference/` に clone した参考実装（afkfish/d1-jdbc-driver, isaac-mcfadyen/d1-jdbc-driver）からの
コード転記は**ライセンスの種類に関わらず一切禁止**。コード・コメント・識別子名の転写を含む。
取り込んでよいのは設計上の考え方・挙動の仕様のみ（§7 参照）。
「短いから」「MIT 部分だから」等の例外判断は行わない。このルールは CLAUDE.md にも明記する
（OpenSpec 1.8 は CLAUDE.md を生成・変更しないため、独自に新規作成してよい）。

## 2. 開発環境

- mac + Docker Desktop 上の devcontainer に Claude Desktop から SSH 接続（構築済みの
  `Host devcontainer-*` + ProxyCommand 構成を流用）。SSH ホスト名: `devcontainer-d1-kotlin-jdbc`
- リモートフォルダ: `/workspaces/d1-kotlin-jdbc`

### devcontainer.json の要点

- イメージ: `mcr.microsoft.com/devcontainers/java:21`
- features: `sshd` に加えて **`ghcr.io/devcontainers/features/node:1` を追加**（OpenSpec CLI が
  Node.js 20.19+ を要求するため。ベースイメージに Node は無い）
- mounts:
  - SSH 公開鍵（read-only bind）
  - `~/.config/d1-jdbc/secrets.env` → `/tmp/d1-secrets.env`（read-only bind）
  - `claude-code-config-${devcontainerId}` → `~/.claude`（named volume）
  - `gradle-cache-${devcontainerId}` → `~/.gradle`（named volume）
- `build/` は named volume に**逃がさない**（shaded JAR をホストの DataGrip から参照するため）

### post-create.sh の要点

- `netcat-openbsd` インストール、公開鍵の authorized_keys 登録
- named volume の chown
- `.bashrc` で `CLAUDE_CONFIG_DIR` と `/tmp/d1-secrets.env` の環境変数伝播
- **`npm install -g @fission-ai/openspec@latest` を追加**

### 送信先制限を導入する場合の許可ドメイン

`services.gradle.org` / `plugins.gradle.org` / `repo1.maven.org` / `api.cloudflare.com` /
**`registry.npmjs.org`**（OpenSpec 用に追加）

### シークレット管理

- `~/.config/d1-jdbc/secrets.env`（ホスト側、chmod 600）に
  `CLOUDFLARE_ACCOUNT_ID` / `CLOUDFLARE_API_TOKEN` / `CLOUDFLARE_D1_DATABASE_ID` を置き、
  コンテナへ read-only bind。リポジトリ内 `.env` 方式は採らない
- この方式は事故的なコミット・複製・コンテキスト混入の確率を下げる策であり、
  コンテナ内からのアクセス制御ではない

### API トークン（払い出し済み・運用ルール）

- 統合テスト専用の Cloudflare 無料アカウントを、既存ユーザーのダッシュボード
  「Create Account」機能（2026-08 提供開始、同一ユーザーで最大 5 Free アカウント）で作成
- **Account API Token（Account Owned Token）** を使用（専用アカウントの
  Manage Account → Account API Tokens で発行・管理）。権限は **D1 / Edit のみ** /
  TTL は短く（2〜4 週間）、失効したら再発行
  - Account API Token は構造的にそのアカウントの外に出られないため、
    「Account Resources の限定し忘れ」が起き得ない
  - Account API Token は `/user/*` 系エンドポイントを呼べないが、ドライバーは
    `/accounts/` 配下の D1 API しか使わないため影響なし（§4-3 参照）
- D1 権限はデータベース単位に絞れないため、被害範囲の限定はアカウント分離で実現している。
  漏洩時に失うのは使い捨てのテスト DB のみ
- 検証（Account API Token 用エンドポイント。`/user/tokens/verify` では Invalid API Token になる）:
  `curl "https://api.cloudflare.com/client/v4/accounts/$CLOUDFLARE_ACCOUNT_ID/tokens/verify" -H "Authorization: Bearer $CLOUDFLARE_API_TOKEN"`
- 将来 CI で統合テストを回す場合はローカル用と別の Account API Token を発行する
  （例: `d1-jdbc-local` / `d1-jdbc-ci`。独立して失効でき、監査ログで経路を区別できる。
  CI 用の TTL は導入時に再考）。現計画の CI はユニットテストのみでトークン不要

## 3. OpenSpec による開発プロセス

### 初回セッションの流れ

1. VS Code「Reopen in Container」→ post-create.sh が nc / Node / OpenSpec CLI をインストール
2. **ユーザーが** VS Code 統合ターミナルで `openspec init` を一度だけ実行（実施済み・v1.8.0）。
   生成物は `openspec/config.yaml`（specs/ changes/ は空）、`.claude/commands/opsx/`、
   `.claude/skills/openspec-*`。CLAUDE.md は生成・変更されない。これらをコミット
3. Claude Desktop から SSH 接続してセッション開始（init 後に開くこと。`/opsx:*` は
   セッション開始時に読み込まれるため）
4. 本ドキュメントの規約類を **`openspec/config.yaml` の `context:`（必要なら `rules:`）** へ記入し、
   CLAUDE.md を新規作成（コード非転記ルール等）→ change A の `/opsx:propose` から実装開始

### コミット対象の区別

- `openspec/`・`.claude/commands/` 等の OpenSpec 生成物: **コミットする**
- `reference/`（参考実装の clone）: **gitignore**（コミットしない）

### change 構成（3 分割）

Opus 5 での長時間自律実行を優先し、change の境界は「人間の判断が価値を持つ地点」にのみ置く。
細粒度の作業チェックポイントは各 change の tasks.md が担う。

| change | 内容 | 完了ゲート |
| --- | --- | --- |
| **A. 基盤** | Gradle 骨格（Wrapper / shadowJar / relocation）+ 最小 JSON パーサ + D1HttpClient（リトライ含む） | ユニットテスト + PBT 全緑、relocation 検証タスク通過（`kotlin/` 直下が JAR に残っていない等） |
| **B. JDBC 縦一本** | Driver / Connection / Statement / ResultSet + 統合テスト。**proposal/design.md で JDBC URL 仕様（§4）を確定しレビューを受ける** | 実 D1 への SELECT が通る（統合テスト緑） |
| **C. 完成** | DatabaseMetaData 系 + PreparedStatement / バッチ / 生成キー + CI（GitHub Actions、ユニットテストのみ）+ README 整備（サポート範囲の明記・DataGrip 設定手順） | CI 緑 + ユーザーの DataGrip 目視確認 |

## 4. JDBC URL 仕様(確定。change B の design.md に転記する)

1. **サブプロトコル**: `jdbc:cloudflare:d1://...`。製品名ベースの多段コロン
   （`jdbc:oracle:thin:` 等と同じ慣行）。作者名は URL に出さず、パッケージ名で表現する
2. **パス**: database_id（UUID）のみ。account_id は URL に含めない
3. **認証情報**: user 欄 = account_id / password 欄 = API トークン（DataGrip の Password 保護と
   一致させる）。プログラム利用向けに Properties キー（`accountId` / `apiToken`）の等価経路を
   用意し、優先順位を design.md に明記。**トークンを URL に含める仕様は禁止**。
   トークン種別（User API Token / Account API Token）は区別せず両対応とする —
   そのためドライバーは `/accounts/` 配下の D1 API のみを呼び、`/user/*` 系エンドポイント
   （`/user/tokens/verify` 等）は一切使わない（Account API Token は `/user/*` を呼べないため）。
   Global API Key（`X-Auth-Email`/`X-Auth-Key` 方式）は非対応
4. **クエリパラメータ**: 今回は実装しない。design.md で将来候補の洗い出しのみ行う
   （大半は D1 API のオプションではなくドライバー挙動設定になる見込み:
   リトライ・タイムアウト・/raw 選択・Sessions API 対応等）
5. **baseUrl**: Properties 限定で注入可能にする（デフォルト `https://api.cloudflare.com`）。
   URL クエリでの指定は攻撃面（細工 URL によるトークン送信先の差し替え）になるため不可。
   MockWebServer テストと DataGrip の Advanced タブから設定できる露出がちょうど良い
6. **パース規則・エラー仕様**:
   - 他人宛 URL → `acceptsURL()` false / `connect()` は例外を投げず null(JDBC の契約)
   - 自分宛だが不正 → `SQLException` 系を投げる。database_id の UUID 形式検証は接続時に行う
     （MySQL/PostgreSQL ドライバー同様、Test Connection で即エラーが出るように）
   - 未知のクエリパラメータ・Properties キーはエラーにする（タイポの静かな無視を防ぐ）
   - `Connection.isValid()` は `SELECT 1` を投げる実装とし、「URL の間違い」と
     「トークン・ネットワークの問題」が別のメッセージで区別されるようにする
   - 例外は状況別サブクラス + SQLState を使い分ける: 形式不正 =
     `SQLNonTransientConnectionException`(08001) / 認証失敗 =
     `SQLInvalidAuthorizationSpecException`(28000) / SQL 構文エラー =
     `SQLSyntaxErrorException`(42000) / リトライ枯渇 =
     `SQLTransientConnectionException`(08006) / 未実装 =
     `SQLFeatureNotSupportedException`(0A000)
7. **参考実装との URL 互換性は意図的に持たない**（design.md に一行明記し、考慮漏れと
   誤解されないようにする）

## 5. 設計指針（Kotlin らしい JDBC 実装）

### ソース構成

```
src/main/kotlin/<自パッケージ>/
├── D1Driver.kt              // java.sql.Driver 実装
├── D1Connection.kt
├── D1Statement.kt / D1PreparedStatement.kt
├── D1ResultSet.kt / D1ResultSetMetaData.kt / D1DatabaseMetaData.kt
├── internal/
│   ├── D1HttpClient.kt      // java.net.http ラッパー。リトライもここ
│   ├── Json.kt              // 自作の最小 JSON パーサ/ライタ
│   └── Unsupported.kt       // 未実装メソッドの共通化
└── resources/META-INF/services/java.sql.Driver   // ServiceLoader 登録
```

- 未実装メソッドは `by` 委譲でデフォルト実装（全メソッド `SQLFeatureNotSupportedException`）に
  委ね、サポートするものだけ override
- ドライバー登録は ServiceLoader（`META-INF/services/java.sql.Driver`）+ クラス初期化時の
  `DriverManager.registerDriver` の両方で行う。`DriverManager` は ServiceLoader で見つけた
  ドライバーを生成するだけで登録しないため、片方だけでは発見されない（JDK 21 の
  `DriverManager.ensureDriversInitialized` を確認。change B 実装時に判明・2026-08-11）。
  JDBC 4.0 が不要にしたのは**利用者側の** `Class.forName` であって、ドライバー側の
  登録ブロックではない
- 仕様上 null を返すメソッドは明示的に `?` 付きで override（platform type 対策）
- D1 API モデルは data class + sealed class（成功/エラーを `when` の網羅性検査付きで表現）
- `DatabaseMetaData.getDriverName()` は `Cloudflare D1 JDBC Driver for JetBrains IDEs` を返し、
  接続情報画面やログ上でサポート範囲（§1）が自己申告されるようにする（change C で実装）

### 参考実装から「考え方」として取り込む観点（コードは見て学ぶだけ、転記禁止）

1. リトライ: 読み取り専用クエリ（SELECT/EXPLAIN/WITH）のみ、HTTP 429/5xx で指数バックオフ最大 3 回
2. PRAGMA 横取り: D1 非対応の PRAGMA（`journal_mode` 等）へ静的応答を返し IDE イントロスペクションを通す
3. 内部テーブル除外: `_cf_*` / `sqlite_*` をスキーマ列挙から隠す
4. `PRAGMA foreign_key_list` による `getImportedKeys()` / `getCrossReference()`
5. `PRAGMA table_info` の結果キャッシュと DDL 時のクリア
6. PRAGMA に渡すテーブル名のクォート（SQL インジェクション対策）
7. `meta.last_row_id` → `getGeneratedKeys()`、`meta.changes` → `executeUpdate()`

## 6. テスト方針

テスト依存はゼロ依存の対象外。Kotest を軸に 3 層構成。

1. **プロパティベーステスト（常時実行）** — kotest-property
   - 自作 JSON パーサのラウンドトリップ性質（最重要）、エスケープ・Unicode・ネスト深度・巨大数値
   - SQL 分類器(読み取り専用判定)、PRAGMA 識別子クォート、型アフィニティ判定
   - 反例は shrink された最小入力を事例ベーステストに固定化して回帰を防ぐ
2. **事例ベースのユニットテスト（常時実行）** — Kotest FunSpec + MockWebServer
   - D1 API の成功・`errors[]`・429/5xx を台本として再現し、リトライ回数・PRAGMA 横取り・
     生成キー・更新件数・内部テーブル除外を検証。baseUrl 注入（§4-5）が前提
3. **統合テスト（環境変数がある時のみ）** — `enabledIf` で `CLOUDFLARE_API_TOKEN` の有無によりゲート
   - 実 D1（`d1-jdbc-driver-test`）への接続・CRUD・`getImportedKeys()`

### 動作確認データの管理（Claude が管理、ユーザーは手動投入しない）

- 統合テストのフィクスチャ: 各テストの setup/teardown で作成・削除。テーブル名は
  `it_` + 実行 ID 等のプレフィックス付きで衝突・消し残しに耐える
- DataGrip 目視確認用データ: コミットされたシードスクリプト（`seed.sql` またはシード用
  Gradle タスク）として実装。外部キー・各種型アフィニティ・日本語文字列を含む固定スキーマで、
  何度でも再構築可能にする
- ユーザーの役割はシード内容のレビューと DataGrip での目視確認

### DataGrip での最終確認（ホスト側・手動）

1. `./gradlew shadowJar` → `build/libs/*-all.jar` がホスト側から見えること
2. DataGrip → Data Sources → Driver 追加 → Custom JARs に登録（ServiceLoader 対応で
   Driver class は自動検出）。URL テンプレートは `jdbc:cloudflare:d1://{database}`、
   User = account_id、Password = API トークン
3. スキーマツリーの外部キー表示、`_cf_*` 非表示を確認

## 7. 実装セッションに残る判断事項

- jvmTarget の具体値: DataGrip の JBR バージョンを確認して確定（§1）
- クエリパラメータ候補の洗い出し内容: change B の design.md 内で整理（§4-4）
- REST `/query` の複数文 1 リクエストの挙動: **実 D1 で実測済み（2026-08-12）**。
  change C のバッチ設計はこの結果を前提にする
  - **原子的**: 途中の文が失敗（制約違反・構文エラーとも）すると先行文もロールバック
    される。Workers の `batch()` と同じ暗黙トランザクション
  - 成功時は `result[]` が文ごとに 1 要素（各自の `meta.changes` / `last_row_id` 付き）
    → `executeBatch()` の `int[]` に素直に写像できる。SELECT を混ぜるとその文の
    `results` に行が返る
  - 失敗時は `result[]` が空・`errors[]` にエラー 1 件。どの文で失敗したかの
    インデックスは返らない
  - **パラメータ + 複数文は API が拒否**（code 7400「params with multiple statements
    is not supported」）→ 複数文 1 リクエストへの写像は素の `Statement.executeBatch()`
    のみ可能。`PreparedStatement` のバッチはリクエスト分割（非原子的）か別手段が必要
  - 残る観察事項: DataGrip のグリッド Submit が `executeBatch()` を使うか（change C の
    DataGrip 目視確認で観察）
- DataGrip 実機スモーク: **実施済み・Test Connection 緑（2026-08-12）**。change B の
  shaded JAR を Custom JAR 登録し、Driver class 自動検出・URL パース・認証・
  `isValid()`（SELECT 1）まで実機で確認できた
  - 判明した点: Test Connection は `Connection.getWarnings()` を呼び、`0A000` だと
    そこで Failed になる → warnings 3 種（Connection / Statement / ResultSet）を
    「null を返す」に修正済み。一方 `getMetaData()` の `0A000` は許容され
    「DBMS: UNKNOWN (no ver.)」表示で続行される（change C で解消される見込み）
  - **change C への申し送り**: warnings チェーンが常に空である挙動は main spec に
    未記載。change C の `jdbc-driver-connection` delta spec に要件として追加すること
  - change C の DataGrip 目視確認は接続確認をやり直す必要はなく、スキーマツリー
    （テーブル一覧・外部キー・`_cf_*` 非表示）とグリッド編集の検証に集中してよい
- change C 実装中に実 D1 で判明した事項（2026-08-12）:
  - **`sqlite_master` への SELECT は通る** → メタデータのテーブル列挙はこの経路で確定
  - **D1 はバージョンを名乗る手段を持たない**: `sqlite_version()` / `sqlite_source_id()` は
    「not authorized to use function」、`PRAGMA compile_options` は `SQLITE_AUTH` で拒否される。
    そのため `getDatabaseProductVersion()` は問い合わせず `unknown` を返す固定値にした
    （必ず失敗する往復を接続ごとに増やさないため。change C design.md D6）
  - **PRAGMA の可否を実測**: D1 が受理するのは `foreign_keys` / `page_size` /
    `recursive_triggers` / `table_info` / `foreign_key_list` / `index_list` / `table_list`。
    `journal_mode` / `encoding` / `locking_mode` / `auto_vacuum` / `synchronous` /
    `temp_store` / `busy_timeout` / `cache_size` / `user_version` / `schema_version` /
    `application_id` / `max_page_count` / `database_list` / `collation_list` /
    `function_list` / `module_list` / `freelist_count` は `SQLITE_AUTH` で拒否される
    → 静的応答表は「拒否されるものだけ」に絞った（`table_xinfo` / `index_info` /
    `index_xinfo` は受理される）
  - **DataGrip のグリッド DML 生成は「実行時に申告される DBMS 名」で決まり、
    Dialect 設定では変わらない**（実機・2026-08-12）: DBMS 不明のままだと SQLite が
    拒否する `AS` 無しテーブル別名付き UPDATE が生成される。ドライバー設定の
    Options → Dialect は補完・ハイライト用で DML 生成に効かない
    → **`getDatabaseProductName()` = `SQLite` を申告する方式を採用**（実験で
    Test Connection と複数行・複数列のグリッド編集 Submit の成功を確認済み）。
    バージョンは実測（3.45 の jsonb まで可・3.48 の if() は不可）に基づく固定値
    3.45.1 を申告。「実体は D1」の識別は getDriverName() と README が担う。
    一時検討した SQLite ドライバー複製方式は不要になり廃止。グリッド Submit の
    単一セル変更は `PreparedStatement.executeUpdate()` で送られる（executeBatch ではない）。
    複数行・複数列の Submit も正式ビルドで成功を確認済み（内部の送信経路の内訳は
    未観察だが挙動に影響なし）。Test Connection 横の「UNKNOWN」表示は DataGrip が
    カスタムドライバーに付ける固定分類で、ドライバーからは変更不可（実害なし）
  - **名前空間を申告しないとスキーマツリーが出ない**（DataGrip 実機・2026-08-12）:
    Test Connection は緑でも、`getCatalogs()` / `getSchemas()` がともに空だと DataGrip は
    テーブルをぶら下げるノードを作れず、`getTables` を呼ばないままツリーが空になる
    → 単一スキーマ `main` を申告し、各列挙行の `TABLE_SCHEM` も `main` にした
    （change C design.md D1-2）
  - **DataGrip のグリッド Submit は常にトランザクションで包む**（実機・2026-08-12）:
    Tx: Auto でも 1 セルの変更でも、無条件に `setAutoCommit(false)` → DML → `commit()` を
    呼ぶ。`supportsTransactions()` = false の申告は見ず、回避する IDE 側の設定も無い。
    change B の「無効化は拒否」仕様のままではグリッド編集が成立しないため、
    **受理する仕様へ変更**（レビュー済み決定の変更・ユーザー承認済み）。
    commit は無操作で成功（各文は送信時点で確定済みなので嘘にならない）。
    さらに **Submit はトランザクション開始直後（DML 前）に防御的な rollback も
    無条件に呼ぶ**（スタックトレースで確定）ため、rollback は「無効化中に書き込みを
    実行した後だけ例外」に精緻化した（取り消すべきものが無い rollback は
    「何も取り消さない」が真なので成功させる。change C design.md D4-2 /
    `jdbc-driver-connection` の MODIFIED 要件） `Connection` の `getCatalog` / `getSchema` /
    隔離水準 / カーソル保持、`Statement` の `setFetchSize` / `setMaxRows` /
    `setQueryTimeout` / 種別申告、`ResultSet` の `getRow` / `isBeforeFirst` /
    `getType`、`ResultSetMetaData` の型申告 18 種がすべて未実装だった。
    IDE はこれらをグリッド描画のたびに呼ぶため change C で実装済み
    （`DatabaseMetaData` 177 メソッド・`ResultSetMetaData` 21 メソッドが 0A000 ゼロ）

## 8. 参考リンク

- Cloudflare D1 HTTP API: https://developers.cloudflare.com/api/resources/d1/
- OpenSpec: https://github.com/Fission-AI/openspec
- JDBC 4.3（java.sql）: https://docs.oracle.com/en/java/javase/21/docs/api/java.sql/module-summary.html
- java.net.http.HttpClient: https://docs.oracle.com/en/java/javase/21/docs/api/java.net.http/java/net/http/HttpClient.html
- Kotest: https://kotest.io/ / Property Testing: https://kotest.io/docs/proptest/property-based-testing.html
- MockWebServer: https://github.com/square/okhttp/tree/master/mockwebserver
- 参考実装（設計思想の参照のみ・コード転記禁止）:
  https://github.com/afkfish/d1-jdbc-driver / https://github.com/isaac-mcfadyen/d1-jdbc-driver
- Claude Code Desktop SSH セッション: https://code.claude.com/docs/ja/desktop#ssh-sessions
- SSH 接続構成の元記事: https://thinkami.hatenablog.com/entry/2026/08/08/220427
