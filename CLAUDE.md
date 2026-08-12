# CLAUDE.md

Cloudflare D1 向け Kotlin 製 JDBC ドライバー（MIT ライセンス・新規実装）。
計画の全体像と確定済みの設計判断は [PLAN.md](PLAN.md) を正とする。
開発は OpenSpec（`/opsx:*` コマンド）によるスペック駆動で進める。恒常規約は
`openspec/config.yaml` の `context:` にも記載してある。

## 最重要ルール: reference/ からのコード転記禁止

`reference/` 配下は参考実装（afkfish / isaac-mcfadyen の d1-jdbc-driver）の read-only clone。

- **コード・コメント・識別子名の転記は、ライセンスの種類に関わらず一切禁止**
- 「短いから」「この部分は緩いライセンスだから」等の例外判断はしない
- 読んで理解してよいのは設計上の考え方・挙動の仕様のみ（リトライ条件、PRAGMA 横取り、
  内部テーブル除外、meta フィールドと JDBC API の対応付けなど）。コードは常にゼロから書く
- `reference/` は gitignore 対象。コミットに含めない

## 環境

- devcontainer（JDK 21 + Node）内で作業する。Gradle は Wrapper を使う（`./gradlew`）
- 接続情報は環境変数 `CLOUDFLARE_ACCOUNT_ID` / `CLOUDFLARE_API_TOKEN` /
  `CLOUDFLARE_D1_DATABASE_ID`（`/tmp/d1-secrets.env` から `.bashrc` 経由で伝播）
- **シークレット値を echo・ログ・テストコード・コミットに出さない**
- 統合テストは `CLOUDFLARE_API_TOKEN` の有無で自動ゲート（Kotest `enabledIf`）。
  実 DB `d1-jdbc-driver-test` は統合テスト専用アカウント内の使い捨て DB で、
  テーブル作成・削除は自由。テスト用テーブルは `it_` プレフィックスを付け teardown で消す
- トークンは Account API Token。ドライバー実装では `/accounts/` 配下の D1 API のみを使い、
  `/user/*` 系エンドポイントは呼ばない（PLAN.md §4-3）
- **コミットは未署名で行う**（署名鍵はコンテナに無い。ホスト側の `/resign-commits` スキルで
  push 前に一括再署名する。詳細は [docs/host-setup.md](docs/host-setup.md)）。
  **`git push` は実行しない**（ユーザーが明示的に行う）

## README の二言語運用

- 正本は `README_JA.md`（日本語）。内容の変更は必ず README_JA.md に対して行う
- `README.md`（英語）は README_JA.md 全文の翻訳。直接編集しない
- README_JA.md を変更したら、**同じ作業単位の中で** README.md を全文再翻訳して同期する
- 英語はできる限り平易な表現にする。ただし平易さで意味が損なわれる場合は正確さを優先する

## ビルド・テスト

- ユニットテスト + PBT: `./gradlew test`（常時実行可能。ネットワーク不要）
- 配布物: `./gradlew shadowJar` → `build/libs/*-all.jar`（ホストの DataGrip から参照される。
  `build/` を volume に移動しない）
- shadowJar 後は relocation を検証する（JAR 内に `kotlin/` 直下のクラスが残っていないこと）

## 設計の要点（詳細は PLAN.md §4–5）

- ランタイム依存は kotlin-stdlib のみ。新しいランタイム依存の追加は禁止
  （テスト依存・ビルドプラグインは対象外）
- JDBC URL: `jdbc:cloudflare:d1://<database_id>` / user=account_id / password=API トークン。
  トークンを URL に含める仕様にしない
- 未実装 JDBC メソッドは `by` 委譲で `SQLFeatureNotSupportedException` に委ねる。
  ドライバー登録は ServiceLoader のみ
