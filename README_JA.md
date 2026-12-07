# d1-kotlin-jdbc-driver

**English: [README.md](README.md)** — この日本語版が正本です。英語版は日本語版からの
翻訳で、内容が食い違う場合は日本語版を正とします。

Cloudflare D1 を JetBrains IDE の Database Tools から扱うための、Kotlin 製 JDBC ドライバー。

D1 の HTTP API を JDBC インターフェースへ変換します。ランタイム依存は kotlin-stdlib だけで、
配布物は relocate 済みの shaded JAR 1 つです。

## サポート範囲

**JetBrains IDE の Database Tools（DataGrip、IntelliJ IDEA Ultimate など）からの利用のみを
サポートします。** アプリケーションへの組み込みなど、他の JDBC ホストでの動作は保証しません。
この範囲はドライバー自身も `DatabaseMetaData.getDriverName()` で
`Cloudflare D1 JDBC Driver for JetBrains IDEs` と名乗ることで申告しています。

Cloudflare Workers は Java 実行環境を持たないため、利用経路として想定していません。

## 使い方

### 1. JAR を入手する

[Releases](https://github.com/thinkAmi/d1-kotlin-jdbc-driver/releases) から最新リリースの
`d1-kotlin-jdbc-driver-<version>-all.jar` をダウンロードします。

自分でビルドする場合:

```bash
./gradlew shadowJar
```

`build/libs/d1-kotlin-jdbc-driver-<version>-all.jar` ができます。

新しいバージョンに更新するときは、新しい JAR をダウンロードし、DataGrip の
**Driver Files** で古い JAR と差し替えてください（登録済みデータソースはそのまま使えます）。

### 2. DataGrip にドライバーを登録する

1. **File → Data Sources and Drivers → Drivers** で `+` を押して新しいドライバーを作る
2. **Driver Files** に上記の JAR を追加する（`META-INF/services` 登録済みなので
   Driver class `dev.thinkami.d1jdbc.D1Driver` は自動検出されます）
3. **URL templates** に `jdbc:cloudflare:d1://{database}` を登録する

> **DBMS が「SQLITE」と表示される理由**: 本ドライバーは DBMS 名として `SQLite` を
> 申告します。JetBrains IDE はこの実行時の申告でデータエディタの SQL 方言を決めるため
> （ドライバー設定の Dialect オプションは補完・ハイライト用で、生成される SQL は
> 変わりません）、ここが SQLite でないとグリッド編集の Submit が SQLite 文法でない
> SQL を生成して D1 に拒否されます。D1 の実体は SQLite なので、この申告は SQL 互換性の
> 宣言として実態と一致しています。接続先が D1 であることはドライバー名
> `Cloudflare D1 JDBC Driver for JetBrains IDEs` で識別できます。DBMS バージョンは
> 実 D1 で利用できる SQLite 機能を実測した結果と矛盾しない固定値を申告します
> （D1 は `sqlite_version()` の実行を拒否するため、実行時には取得できません）。
> なお Test Connection の横に灰色で表示される「UNKNOWN」は、DataGrip がカスタム
> ドライバーに付ける固定の分類ラベルで、ドライバー側からは変更できません（実害は
> ありません。方言判定は上記の実行時申告で正しく行われます）

### 3. データソースを作る

| 項目 | 値 |
| --- | --- |
| URL | `jdbc:cloudflare:d1://<database_id>`（database_id は UUID） |
| User | Cloudflare の account_id |
| Password | Cloudflare API トークン（D1 の Edit 権限） |

**API トークンを URL に含める書き方はありません。** トークンは必ず Password 欄
（またはプログラム利用時の `apiToken` プロパティ）で渡します。

接続プロパティは以下だけを認識します。認識できないキーはタイポの見落としを防ぐため
エラーになります。

| キー | 意味 |
| --- | --- |
| `user` / `accountId` | account_id（両方指定するなら同じ値にする） |
| `password` / `apiToken` | API トークン（同上） |
| `baseUrl` | 接続先ベース URL（既定: `https://api.cloudflare.com`）。テスト用 |

## できること・できないこと

できること:

- `Statement` / `PreparedStatement` によるクエリと更新（パラメータは D1 の `params` として送信）
- `DatabaseMetaData` によるテーブル・ビュー・列・主キー・外部キーの列挙
  （D1 の内部テーブル `_cf_*` と SQLite の `sqlite_*` はスキーマツリーに出ません）
- `Statement.RETURN_GENERATED_KEYS` による生成キー（`meta.last_row_id`）の取得
- バッチ実行（下記の注意を参照）

できないこと:

- **トランザクションによる取り消し（rollback）**。D1 の HTTP API に対話的トランザクションが
  無いため、各文は実行された時点で確定します。`setAutoCommit(false)` と `commit()` は
  互換性のために受け付けますが（DataGrip のグリッド編集の Submit が無条件に呼ぶため）、
  原子性は生じません。**`rollback()` は「取り消すべき書き込みが無い場合」だけ成功し、
  書き込みを実行した後は失敗して「実行済みの文の効果は残っている」ことを伝えます**。
  グリッド編集の Submit が途中で失敗した場合、成功済みの変更は戻りません
- BLOB / 日付時刻型の専用アクセサ、索引の列挙（`getIndexInfo` は空を返します）
- DBMS バージョンの実行時取得。D1 は `sqlite_version()` を拒否するため、実測に基づく
  固定値を申告します（前述）

### バッチの原子性に注意

2 種類のバッチで原子性が異なります。D1 の API がパラメータ付きの複数文を受け付けないため、
実装上どうしても分かれます。

| | 送信 | 原子性 | 途中で失敗したら |
| --- | --- | --- | --- |
| `Statement.executeBatch()` | 全文を 1 リクエスト | **原子的** | どの文の効果も残らない |
| `PreparedStatement.executeBatch()` | 項目ごとに 1 リクエスト | **原子的でない** | 成功済みの項目は残る |

`PreparedStatement` のバッチが途中で失敗したときは、`BatchUpdateException.getUpdateCounts()`
に「そこまでに成功した件数」が入ります。`Statement` のバッチでは D1 が失敗位置を返さず、
かつ全体がロールバックされるため、この配列は常に空です。

## 開発

```bash
./gradlew test        # ユニットテスト + プロパティベーステスト（ネットワーク不要）
./gradlew shadowJar   # 配布 JAR + relocation / サービス登録の検証
./gradlew seedD1      # 目視確認用のシードデータを実 D1 へ投入する
```

統合テストは `CLOUDFLARE_ACCOUNT_ID` / `CLOUDFLARE_API_TOKEN` / `CLOUDFLARE_D1_DATABASE_ID`
が揃っている環境でだけ動きます。CI ではこれらを設定していないため、統合テストは自動的に
スキップされます。

設計の全体像は [PLAN.md](PLAN.md) を参照してください。

### 開発セッションの始め方・終わり方

開発はすべて devcontainer 内で行います（ホスト側の 1 回きりの準備は
[docs/host-setup.md](docs/host-setup.md) を参照）。

1. **接続**: VS Code で「Reopen in Container」でコンテナを起動し、ターミナルからは
   SSH でコンテナに入る（`ssh devcontainer-d1-kotlin-jdbc`。接続設定は
   [docs/host-setup.md](docs/host-setup.md) の「SSH 接続」を参照）
2. **作業**: OpenSpec のスペック駆動で進める（`/opsx:*` コマンド。規約は
   [CLAUDE.md](CLAUDE.md) と [PLAN.md](PLAN.md)）。コンテナ内のコミットは
   **未署名のまま**でよい
3. **push**: コンテナからは push できない設計。ホスト（mac）側で
   `/resign-commits`（または `resign-commits.sh`）を実行して未署名コミットを
   レビュー + 一括再署名してから、ホストで `git push` する。
   **再署名はコミットハッシュを変えるため、必ず push 前に行う**

### リリース手順

`build.gradle.kts` の `version` を上げて master へ push すると、CI（release.yml）が
テストとビルドを行い、shaded JAR を添付した **draft release** を作成します
（タグ `v<version>` が既に存在するバージョンでは何もしません）。draft の内容を
確認して GitHub UI で publish するとタグが作られ、リリースが確定します。

本リポジトリは immutable release を有効にしているため、publish 後のタグと
アセットは変更・削除できません。リリースに問題が見つかった場合は、バージョンを
上げて新しいリリースを作り直します（publish 前の draft はいつでも破棄できます）。

## ライセンス

MIT License. 詳細は [LICENSE](LICENSE) を参照してください。

## 謝辞

先行する 2 つの D1 JDBC ドライバー実装から、挙動の仕様（リトライ条件、D1 非対応 PRAGMA への
静的応答、内部テーブルの除外、`meta` フィールドと JDBC API の対応付けなど）について
多くを学びました。

- [afkfish/d1-jdbc-driver](https://github.com/afkfish/d1-jdbc-driver)
- [isaac-mcfadyen/d1-jdbc-driver](https://github.com/isaac-mcfadyen/d1-jdbc-driver)

本リポジトリは新規実装であり、**これらからコード・コメント・識別子名を転記していません**
（ライセンスの種類に関わらず、方針として無条件に禁止しています）。取り込んだのは
設計上の考え方と挙動の仕様だけです。


## 関係ブログ

- [Cloudflare D1を読み書きできる、JetBrains IDE向けのJDBCドライバーをKotlinで作ってみた - メモ的な思考的な](https://thinkami.hatenablog.com/entry/2026/08/15/233350)