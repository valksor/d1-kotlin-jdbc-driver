# Change C: 完成 — 設計

## Context

change B までで `dev.thinkami.d1jdbc` に Driver / Connection / Statement / ResultSet の
縦一本が通り、DataGrip の Test Connection も緑（動機は proposal.md、要件は 4 つの
delta spec を正とする）。未実装メソッドは `by` 委譲で `SQLFeatureNotSupportedException`
（`0A000`）に落ちる構造なので、本 change は「必要なメソッドを override して埋める」
作業が中心になる。DataGrip のイントロスペクションは `getMetaData()` →
テーブル・列・キーの列挙という順で `0A000` に当たるため、ここを埋めることが
完了ゲート（スキーマツリー表示）に直結する。

バッチ設計は PLAN.md §7 の実測結果（複数文 1 リクエストは原子的 /
パラメータ + 複数文は code 7400 で拒否）を前提とする。

## Goals / Non-Goals

**Goals:**

- DataGrip のイントロスペクションが `0A000` に当たらず完走し、スキーマツリー
  （テーブル・列・主キー・外部キー、`_cf_*` 非表示）が表示される状態にする
- メタデータ列挙・PRAGMA 静的応答・空結果集合を、HTTP を伴わない
  「ローカル行データからの ResultSet 構築」1 つの仕組みに集約する
- Statement バッチ（原子的）と PreparedStatement バッチ（非原子的）の意味論の違いを
  仕様・テスト・README の 3 か所で一貫させる
- CI（ユニットテストのみ）と README を整え、ユーザーの目視確認だけで
  リリース判断できる状態にする

**Non-Goals:**

- 列の SQL 型・精度の完全な申告（`ResultSetMetaData.getColumnType` の精密化は
  アフィニティベースの近似まで）
- DataGrip 以外の JetBrains 製品での個別検証（Database Tools 共通実装を信頼する）
- 性能最適化（メタデータの先読み・並列取得等）

## Decisions

### 1. メタデータの取得経路: sqlite_master + PRAGMA

- テーブル・ビュー列挙（`getTables`）は
  `SELECT name, type FROM sqlite_master WHERE type IN ('table','view')` を D1 へ発行して得る。
  内部テーブルの除外（`_cf_*` / `sqlite_*`）は SQL の WHERE ではなく**クライアント側の
  フィルタ**で行う（除外規則を 1 か所の関数にまとめ、ユニットテスト・PBT の対象にするため）
- 列（`getColumns`）と主キー（`getPrimaryKeys`）は `PRAGMA table_info(<quoted>)`、
  外部キー（`getImportedKeys` / `getCrossReference`）は `PRAGMA foreign_key_list(<quoted>)`
  から組み立てる（PLAN.md §5 の観点 4）
- PRAGMA へ渡す識別子は自前のクォート関数（`"` を `""` に二重化して `"..."` で囲む）を
  必ず通す（PLAN.md §5 の観点 6）。この関数は PBT の対象（任意文字列でラウンドトリップ・
  構造破壊なし）
- JDBC のパターン引数（`%` / `_`）は SQLite の `LIKE` に流さず、クライアント側で
  正規表現へ変換して照合する（エスケープ規則を自分で握り、D1 への余計な往復を避ける）

**代替案**: 列挙をすべて 1 本の SQL（`sqlite_master` の JOIN）で済ませる案は、
D1 が PRAGMA を関数形式（`pragma_table_info`）でサポートするか不確実なため採らない。
PRAGMA 直発行は参考実装でも実績のある経路（挙動仕様としての参照。コードは見ない）。

### 1-2. 名前空間: 単一スキーマ `main` を申告する【DataGrip 実機で判明・2026-08-12】

当初はカタログ・スキーマとも「持たない」（列挙は空・`supportsSchemasIn*` = false）と
申告していたが、DataGrip の目視確認で **Test Connection 緑なのにスキーマツリーが空**に
なることが判明した。DataGrip の汎用イントロスペクタはカタログ／スキーマのノードを
作ってからテーブルをぶら下げるため、名前空間が 1 件も無いとテーブルの置き場自体が
作られず、`getTables` まで到達しない。

対応: SQLite の主データベース名に合わせ、単一スキーマ **`main`** を申告する
（D1 自身も `PRAGMA table_list` で schema=main と答える）。

- `getSchemas()` は `main` の 1 行だけを返す。カタログの列挙は空のまま
- テーブル・列・キーの列挙が返す行の `TABLE_SCHEM` / `PKTABLE_SCHEM` /
  `FKTABLE_SCHEM` も `main` にする（null のままだとスキーマノードに紐づかない）
- `supportsSchemasInTableDefinitions` / `InDataManipulation` / `InIndexDefinitions` を
  true にする（SQLite は `main.t` 修飾を受け付ける。false だと IDE がスキーマ列挙を省く）
- `Connection.getSchema()` も `main` を返して申告を一致させる
- スキーマ引数の照合は寛容にする: null・空文字は一致扱い（厳密な JDBC 解釈では
  空文字は「スキーマ無し」だが、厳しすぎるとツリーが空に戻る事故に直結する）

### 2. ローカル行 ResultSet: メタデータ・静的応答の共通基盤

`D1ResultSet` の行ソースを「D1 レスポンス由来」と「ローカル構築の行リスト」の
両方から作れるようにする（内部コンストラクタまたはファクトリの追加）。これを

- メタデータ列挙の結果集合（JDBC 規定の列構成）
- D1 非対応 PRAGMA への静的応答
- 空結果集合（`getProcedures` 等・生成キー未取得時）

の 3 用途で共用する。型変換・カーソル・クローズ挙動が main spec
（jdbc-statement-resultset）の既存要件のまま揃うのが利点。

### 3. PRAGMA 横取り: 静的応答表 + 通過リスト

SQL 分類器（change A）に PRAGMA 検出を足し、Statement 実行時に横取りする:

- **静的応答表**: `journal_mode` → `wal` 等、D1 が受け付けないが IDE が発行する
  PRAGMA に「SQLite としてもっともらしい 1 行」を返す。表は 1 つの定数マップに集約
- **通過**: 表に無い PRAGMA（`table_info` / `foreign_key_list` 等）はそのまま D1 へ
- 初期の表は参考実装の**挙動仕様**（どの PRAGMA を握るか）を参考に最小構成で作り、
  DataGrip 目視確認で不足が出たら追記する（Open Question 1）

**実測による確定（2026-08-12・実 D1）**: どの PRAGMA を D1 が受け付けるかを実際に測り、
表の中身を「D1 が拒否するものだけ」に絞った。D1 は非対応 PRAGMA を `SQLITE_AUTH`
（vendor code 7500）で拒否する。

| D1 が受理（横取りしない） | D1 が拒否（静的応答表に入れる） |
| --- | --- |
| `foreign_keys` / `page_size` / `recursive_triggers` / `table_info` / `foreign_key_list` / `index_list` / `table_list` | `journal_mode` / `encoding` / `locking_mode` / `auto_vacuum` / `synchronous` / `temp_store` / `busy_timeout` / `cache_size` / `user_version` / `schema_version` / `application_id` / `max_page_count` |

D1 が答えられるものを横取りすると実際の設定と食い違うため、受理されるものは表から外した。

値の設定を伴う PRAGMA（`PRAGMA foreign_keys = ON` 等）が静的応答表に該当する場合も
成功として握りつぶす（IDE の接続初期化を止めないため）。

### 4. バッチ実行: Statement は 1 リクエスト、PreparedStatement は分割

| | Statement | PreparedStatement |
| --- | --- | --- |
| 送信 | 記録 SQL を `;` 連結し 1 リクエスト | パラメータ組ごとに 1 リクエスト |
| 原子性 | **原子的**（D1 の暗黙トランザクション） | **非原子的** |
| 成功時 | `result[]` の各 `meta.changes` → `int[]` | 各レスポンスの `meta.changes` → `int[]` |
| 失敗時 | 全文ロールバック。`BatchUpdateException`（updateCounts は空 = どの文も未確定） | 失敗項目で中断。`BatchUpdateException`（成功済み項目の updateCounts を保持） |

- D1 は失敗文のインデックスを返さないため、Statement バッチの失敗では
  updateCounts を捏造しない（delta spec のとおり）
- `;` 連結時、記録 SQL 内の文字列リテラル中の `;` は問題にならない
  （連結するだけで分割はしない。分割は D1 側が行う）
- `Statement.RETURN_GENERATED_KEYS` とバッチの併用は考慮しない（JDBC でも未定義）

**代替案**: PreparedStatement バッチも SQL へ値を埋め込んで 1 リクエスト化すれば
原子的にできるが、「バインド値を SQL に埋め込まない」（jdbc-prepared-statement delta の
MUST NOT・インジェクション防止）に反するため採らない。非原子的である旨は README にも書く。

### 4-2. setAutoCommit(false) の受理【DataGrip 実機で判明・2026-08-12】

change B は「自動コミットの無効化は拒否する（rollback で戻せると誤解させない）」と
決めていたが（change B design.md D5・レビュー承認済み）、DataGrip の目視確認で
**グリッド編集の Submit が成立しない**ことが判明し、受理へ変更した（ユーザー承認済み）。

実測で分かった DataGrip の挙動:

- グリッドの Submit は、ツールバーの Tx モードが **Auto でも**、変更が **1 セルでも**、
  無条件に `setAutoCommit(false)` → DML → `commit()` の呼び出し列を使う
- `DatabaseMetaData.supportsTransactions()` = false の申告は参照されない
- これを回避する IDE 側の設定は無い（Tx ドロップダウン / データソース Options の
  Transaction control / Settings の Submit changes immediately いずれも呼び出し列を
  変えない。JetBrains 公式ドキュメントにもこの JDBC レベルの挙動は明記されていない）

変更後の線引き — 「嘘になるかどうか」で切る:

| 呼び出し | 挙動 | 理由 |
| --- | --- | --- |
| `setAutoCommit(false)` | 受理（状態を覚えるだけ） | 拒否するとグリッド編集が使えない |
| 実行 | 従来どおり各文が送信時点で確定 | D1 に対話的トランザクションは無い |
| `commit()`（無効化中） | 無操作で成功 | 「すべて確定済み」は文字どおり真で、嘘にならない |
| `rollback()` | **常に例外**（効果が残っている旨をメッセージに含める） | 成功させると「戻った」という嘘になる。ここが change B から守り続ける唯一の線 |

**代替案**: rollback も無操作で成功させれば IDE のエラーは完全に消えるが、Submit 失敗時に
「変更が戻った」とホストと利用者の双方に誤解させるため採らない（change B が拒否仕様を
選んだ理由そのもの）。

**追補（同日）**: setAutoCommit(false) を受理しただけでは Submit はまだ失敗した
（rollback の例外が最後に表示され、元の失敗を隠す）。実測で DML 自体（`main.` 修飾付き・
プリペアド含む）は D1 を通ることを確認したため、原因は Submit 経路の補助呼び出しで残っていた
0A000 と判断し、嘘にならない範囲で受理を広げた:

- `setTransactionIsolation(標準水準)` → 無操作で受理（IDE はトランザクション開始時に
  設定する。D1 は各リクエストを原子的・直列に実行するため、どの水準の要求も実挙動が
  下回らない。問い合わせは実態の TRANSACTION_NONE を返し続ける）
- `PreparedStatement.getParameterMetaData()` → 個数（プレースホルダ数）は正確に、
  型は「不明」を表す JDBC の値で答える
- `setSavepoint()` は据え置き（原理的に支えられない。`supportsSavepoints()` = false を
  IDE が尊重するかは目視確認で観察する）

教訓として、グリッド Submit の経路（トランザクション制御・パラメータ準備）で IDE が
呼びうるメソッドは「例外にせず、嘘にならない値で答える」を原則とする。

**追補 2（同日・スタックトレースで確定）**: 上記の後も Submit は失敗した。Submit の
スタックトレースには rollback の例外だけが載っており（他の失敗は無い）、DML は D1 に
届いていなかった。つまり **DataGrip はトランザクション開始直後（DML を送る前）に、
セッションを綺麗にするための防御的な rollback を無条件に呼ぶ**。rollback を常に例外に
していたことが Submit を殺していた。

対応: rollback の拒否条件を「嘘になる場合だけ」に精緻化した。無効化中に書き込みの
可能性がある文（読み取り・PRAGMA 以外）を実行したかを接続が記録し、

- 記録なし → rollback は無操作で成功（「何も取り消さない」は文字どおり真）
- 記録あり → 従来どおり例外（効果は取り消せていないため）。commit または
  setAutoCommit で区間が締まると記録はリセットされる

副次効果として、単文の Submit が DML 段階で失敗した場合もその文の効果は無いため
rollback が成功し、利用者には本来の DML エラーがそのまま見える（rollback の例外が
本当の原因を隠す、今回のような事態を防げる）。

**追補 3（同日）**: トランザクション経路の突破後、DataGrip が生成した DML 自体が
D1 に拒否される事象を確認した。DBMS 不明（Generic 方言）のまま使うと DataGrip は
`AS` 無しのテーブル別名付き UPDATE（`UPDATE main.<table> t SET t.<col> = ...`）を
生成するが、SQLite の UPDATE 構文は別名に `AS` を必須とするため構文エラーになる。
ホストが生成する SQL をドライバーで書き換えることはしない（方針）。
あわせて観察: 単一セル変更の Submit は `PreparedStatement.executeUpdate()` で
送られる（`executeBatch()` ではない。Open Question 3 の部分回答。複数行変更時の
挙動は目視確認で引き続き観察）。

**追補 4（同日）**: 当初の対応案「ドライバー設定の Options タブで Dialect に SQLite を
選ぶ」は**効かないことが実機で判明**した。Dialect 設定はエディタの補完・ハイライトに
しか作用せず、データエディタの DML 生成は「DataGrip がそのドライバーをどの DBMS
種別として扱うか」で決まる（カスタムドライバーは常に不明 = 汎用生成。JetBrains の
サポートフォーラムに同一事例あり: basic support の Mimer SQL で同じ別名付き UPDATE が
拒否される）。正しい対応は **DataGrip 同梱の SQLite ドライバーを複製して Driver Files を
本ドライバーの JAR に差し替える**こと。複製ドライバーは DBMS 種別 SQLITE を引き継ぐため、
DML 生成・イントロスペクションとも SQLite 用になる。README の手順を書き換えた。

なお参考実装の README も Dialect 設定を「自動補完のために必要」と説明しており
（DML 生成のためではない）、オリジナルの isaac-mcfadyen 版は Known issues に
「テーブル形式の UI からの直接編集は非対応（SQL での編集は可能）」と明記していた。
つまり Dialect 指定のセットアップでグリッド編集が動かないのは当時からの既知の制限で、
DataGrip のバージョンアップによる挙動変更ではない。グリッド編集の成立は
参考実装が解決しなかった領域である。

関連: isaac-mcfadyen 版の未マージ PR #7（2.0 ブランチ）は、product name を
"SQLite"・product version を固定値で返す「実行時に SQLite を騙る」方式で DataGrip に
SQLite として認識させようとしている（狙いは本 change の複製方式と同じ
「DBMS 種別を SQLITE にする」こと）。ただし同ブランチの README でもグリッド編集
非対応の Known issues は残っており、改善の主張・検証は無い。本 change は自己申告の
正直さ（DBMS 名 = Cloudflare D1）を保てる複製方式を採る。複製方式で不足した場合の
次の実験候補として記録しておく（採る場合は spec の変更としてレビューを要する）。

**追補 5（同日・最終決定）**: DBMS 名だけを SQLite にした実験ビルドをユーザーが
素のカスタムドライバー（User/Password 欄あり）で検証し、**Test Connection と
複数行・複数列のグリッド編集 Submit の双方が成功**した。これで「DataGrip は実行時の
`getDatabaseProductName()` で DML 方言を決める」ことが確定したため、次を正式採用した:

- `getDatabaseProductName()` = `SQLite`（IDE の方言判定のため。「実体は D1」の申告は
  `getDriverName()` と README が担う）
- `getDatabaseProductVersion()` = 実測に基づく固定値 `3.45.1`（D1 で SQLite 機能の
  有無を実測: 3.45 の `jsonb` までは利用可、3.48 の `if()` は不可。IDE がバージョン
  依存機能の使用可否を判断するため過大申告しない）
- **SQLite ドライバー複製方式は廃止**（README から削除）。認証は通常の User/Password
  欄に戻り、複製方式に伴う 2 つの問題（Advanced タブでのトークン平文保存・DataGrip が
  注入する Xerial プロパティと未知キー厳格拒否の衝突）は発生しなくなったため、
  未知キー拒否の仕様変更提案は**取り下げ**
- 複製方式に備えて拡張した PRAGMA 静的応答（`database_list` 等）は、SQLite 判定下の
  イントロスペクションでも呼ばれうるため**残す**
- バージョン運用: リリースまで 0.0.x 系を検証ビルドごとに単調増加（今回 0.0.3）。
  **0.1.0 への引き上げはユーザーのリリース判断があったときだけ**行う（PLAN.md §1）

これに伴い SQLite 用イントロスペクタが発行する問い合わせを実 D1 で実測し、
静的応答表を拡張した（応答を複数列・複数行対応に一般化）:

- D1 が受理: `table_xinfo` / `index_info` / `index_xinfo` / `sqlite_master` の
  `sql` 列（DDL 原文）/ `rowid` 参照
- D1 が拒否 → 静的応答に追加: `database_list`（main の 1 件）/ `collation_list`
  （BINARY・NOCASE・RTRIM）/ `function_list`（空）/ `module_list`（空）/
  `freelist_count`（0）

### 5. 生成キー: 実行時にスナップショット

更新実行の完了時に `meta.last_row_id` を文へ記録し、`getGeneratedKeys()` は
記録値から**ローカル行 ResultSet**（列名 `last_insert_rowid()` ではなく単純な
`GENERATED_KEY` 相当の 1 列）を作って返す。`RETURN_GENERATED_KEYS` が
指定されなかった実行では記録せず空を返す（delta spec のとおり）。

### 6. DBMS 自己申告

- `getDatabaseProductName()` = `Cloudflare D1`（静的）
- `getDatabaseProductVersion()` = `unknown`（静的）。
  **当初は `SELECT sqlite_version()` を発行して接続単位でキャッシュする設計だったが、
  実 D1 で測ったところ D1 はバージョンを名乗る手段を一切持たないことが分かったため、
  問い合わせ自体をやめた（2026-08-12）**。`sqlite_version()` と `sqlite_source_id()` は
  「not authorized to use function」、`PRAGMA compile_options` は `SQLITE_AUTH` で拒否される。
  必ず失敗する問い合わせを接続のたびに送っても往復とエラーが増えるだけなので、
  ここではネットワークに触れない。空文字を返さないのは、IDE の表示が
  「バージョン不明」ではなく「DBMS 不明」に落ちるのを避けるため（delta spec の要件どおり）。
  `getDatabaseMajorVersion()` / `getDatabaseMinorVersion()` は 0 を返す
- `getDriverName()` = `Cloudflare D1 JDBC Driver for JetBrains IDEs`、
  `getDriverVersion()` = Gradle の project version をリソース経由で埋め込み
  （`Driver.getMajorVersion()` と同源にして食い違いを防ぐ）

### 7. table_info キャッシュ

- 接続単位の `Map<テーブル名, table_info 結果>`。`foreign_key_list` も同様に扱う
- SQL 分類器で DDL（CREATE / ALTER / DROP）を検出したら、その接続のキャッシュを
  **全クリア**（テーブル単位の無効化はしない。DDL 頻度は低く、全クリアで十分）
- 他接続からの DDL は検知できない（トレードオフ参照）

### 8. CI: GitHub Actions・ユニットテストのみ

- `.github/workflows/ci.yml`: push / PR で `./gradlew test` → `./gradlew shadowJar` +
  relocation 検証タスク。JDK 21（Temurin）+ Gradle Wrapper
- シークレットは一切設定しない。統合テストは `CLOUDFLARE_API_TOKEN` 不在により
  Kotest の `enabledIf` で自動スキップされる（この「トークン無しでも緑」自体が
  ゲートの検証項目）

### 9. シードスクリプトと README

- `seed.sql` をリポジトリ直下にコミット: 外部キーを持つ 2〜3 テーブル
  （`users` / `orders` 等）+ 各種型アフィニティ + 日本語文字列。`DROP TABLE IF EXISTS` から
  始め、何度流しても同じ状態になる冪等スクリプトにする
- 投入は Gradle タスク `seedD1`（環境変数から接続し、自ドライバー経由で `seed.sql` を
  実行する = ドッグフーディング）。トークン不在時は明示メッセージでスキップ
- README: サポート範囲（JetBrains IDE の Database Tools のみ・他ホスト非保証）、
  DataGrip 設定手順（PLAN.md §6 の手順を清書）、バッチの原子性の注意、
  MIT ライセンス、参考実装への謝辞（コード非転記の方針込み）

## Risks / Trade-offs

- [DataGrip が想定外のメタデータメソッドを呼び `0A000` で落ちる] → 列挙系は空結果集合を
  返す方針（delta spec）で大半を吸収。目視確認で残りを洗い出し、必要なら静的応答を追記
- [`sqlite_master` への SELECT を D1 が拒否する可能性] → 統合テストで最初に検証する
  タスクを置く。拒否される場合は `PRAGMA` ベースの代替（Open Question 2）へ切り替え、
  spec は列挙の挙動しか定めていないので影響は design 内で閉じる
- [PRAGMA 静的応答表の不足] → 目視確認フェーズで DataGrip のクエリログから不足分を
  特定して追記する前提。表の追記はコード 1 行 + テスト 1 件で済む構造にする
- [他接続からの DDL でキャッシュが古くなる] → 許容する。DataGrip は 1 接続で
  イントロスペクションし、Refresh で接続し直すため実害が薄い。README には書かない
  （JDBC 一般でもメタデータの他者変更即時反映は保証されない）
- [PreparedStatement バッチの非原子性をユーザーが原子的と誤解] → spec・README・
  `BatchUpdateException` メッセージの 3 点で明示
- [CI の Gradle 依存ダウンロードが不安定] → actions のキャッシュ（setup-gradle）を使う。
  リトライはしない（不安定なら都度対処）

## Open Questions

1. PRAGMA 静的応答表の最終的な網羅リスト — 実 D1 で受理／拒否を実測して初期表を確定した
   （Decision 3 の表・2026-08-12）。IDE が他の PRAGMA を発行するかは DataGrip 目視確認で観察し、
   必要なら足す（spec は「表にあるものは静的応答・無いものは通過」という挙動だけを定めており、
   表の中身はタスク内で更新できる）
2. ~~`sqlite_master` SELECT の D1 での可否~~ — **解決（2026-08-12）**: 実 D1 で通ることを
   統合テストで確認済み。代替経路は不要
3. DataGrip のグリッド Submit が `executeBatch()` を使うか — 目視確認で観察し、
   結果を PLAN.md §7 に追記する（change C の実装には影響しない。観察のみ）

## 完了ゲートの充足（2026-08-12）

PLAN.md §3 の change C 完了ゲート「CI 緑 + ユーザーの DataGrip 目視確認」を両方満たした。

- **CI 緑**: GitHub Actions（thinkAmi/d1-kotlin-jdbc-driver）の初回実行が success。
  シークレット無しでユニットテスト + PBT（350 件超）→ shadowJar + relocation /
  サービス登録検証まで通過。統合テストは enabledIf により自動スキップ
- **DataGrip 目視確認**: Test Connection（DBMS: SQLite 3.45.1 / Driver: Cloudflare D1
  JDBC Driver for JetBrains IDEs 0.0.3）、スキーマツリー（テーブル・ビュー・列・
  主キー・外部キー・自己参照 FK・`_cf_*` と `sqlite_*` の非表示）、シードデータの
  グリッド表示、グリッド編集の Submit（単一セル・複数行・複数列）をユーザーが確認
- ローカルは push 時に再署名された歴史（tree 一致を確認のうえ origin に整列）

