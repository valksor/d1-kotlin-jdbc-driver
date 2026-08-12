# add-release-workflow Proposal

## Why

change A〜C の完了でドライバーは DataGrip での実用状態に達したが、配布手段が
「ローカルで `./gradlew shadowJar` した JAR を手で参照する」しかない。利用者
（当面は作者本人）が安定した URL から検証可能な JAR を取得できるよう、CI で
ビルドした shaded JAR を GitHub Release として公開する仕組みを整える。
Release は immutable release（publish 後のタグ・アセットの変更・削除を GitHub が
拒否する設定）を前提とし、「他人の IDE に読み込ませるバイナリ」として
改竄不能性と出所検証可能性を持たせる。

## What Changes

- リリースワークフロー `release.yml` を新設する（main への push で起動）:
  - `build.gradle.kts` の `version` を読み、タグ `v<version>` が**既に存在すれば
    何もしない**（タグ不存在方式。バージョン上げ忘れは沈黙するが、それは
    「上げるまで何も起きない」安全側の挙動として許容する）
  - タグが無ければ test + shadowJar を実行し、成果物の JAR が**ちょうど 1 個**
    であることを検証したうえで、**draft release** を作成する
    （JAR 添付・`--generate-notes`・`--target` でワークフロー実行時の SHA に固定）
  - 同一バージョンの draft が既に存在する場合は削除して最新 SHA で作り直す
    （draft はタグを作らないため、タグの掃除は不要）
  - publish は人間が GitHub UI で行う手動ゲート。publish 時点でタグが作成され、
    immutable release として凍結される
- バージョン表記から `-SNAPSHOT` 慣習を廃止する。まず `0.0.3` でワークフローの
  動作確認を行い、うまく回ることを確認後 `0.1.0` に上げる
- `ci.yml` / `release.yml` の actions 参照を**コミット SHA ピン留め**に統一する
- `release.yml` はシークレット不要（統合テストは `CLOUDFLARE_API_TOKEN` 不在で
  自動スキップ — 既存の `build-distribution` 要件どおり）。permissions は
  job 単位の最小権限（release 作成 job のみ `contents: write`）とし、
  checkout は `persist-credentials: false` とする
- リポジトリ設定での immutable release 有効化は GitHub 上の手動操作として
  タスクに明記する（ワークフローからは設定できない）

## Capabilities

### New Capabilities

- `release-publishing`: バージョン付き Release の作成条件（タグ不存在方式）、
  draft + 手動 publish の運用、成果物検証（JAR 1 個・SHA 固定）、
  immutable release 前提の不変性、ワークフローの権限・ピン留めの衛生要件

### Modified Capabilities

（なし — `build-distribution` の要件（JAR の内容・検証・テストのゲート）は
変更しない。release.yml はそれらの既存 Gradle タスクを呼び出すだけ）

## Impact

- 追加: `.github/workflows/release.yml`
- 変更: `.github/workflows/ci.yml`（actions の SHA ピン留めのみ。ジョブ構成は不変）
- 変更: `build.gradle.kts` の `version`（`0.0.3-SNAPSHOT` → `0.0.3`、検証後 `0.1.0`）
- 変更: `README.md`（Release からの JAR 取得手順を追記）
- 手動操作: リポジトリ設定で immutable release を有効化（GitHub UI）。
  draft の publish も毎回 GitHub UI で行う
- ランタイムコード（`src/`）への変更なし

## Non-goals

- **Maven Central / JetBrains Marketplace 等への公開**: 配布は GitHub Release のみ
- **CHANGELOG.md の導入・changelog 自動 patch**: リリースノートは GitHub の
  自動生成（`--generate-notes`）で足りる（利用者は当面作者本人のみ）
- **pinact 等によるピン留めの継続検査ワークフロー**: 今後活発な開発を想定して
  いないため、依存する仕組みを増やさない（ピン留め自体は行う）
- **SNAPSHOT 方式のリリーストリガー**: タグ不存在方式を採用したため不要
- **バージョン上げ忘れの自動検知**: 多発する場合は AI スキル等の運用側で対処する
