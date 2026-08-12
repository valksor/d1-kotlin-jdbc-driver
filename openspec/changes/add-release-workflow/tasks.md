# add-release-workflow — タスク

## 1. ワークフロー実装（devcontainer 内で完結）

- [x] 1.1 ci.yml の actions 参照をコミット SHA ピン留めに変更する（ジョブ構成は不変。検証: `grep -E 'uses:' .github/workflows/ci.yml` の全行が `@<40 桁 16 進> # v<タグ>` 形式）
- [x] 1.2 release.yml を新設する: main push トリガー・1 job・タグ存在チェックで早期終了 → `./gradlew test` → `./gradlew shadowJar` → JAR 個数検証（ちょうど 1 個）→ 既存 draft 削除 → `gh release create --draft --generate-notes --target <SHA>`（design D1〜D6。検証: YAML として構文正当 + `uses:` 全行が SHA ピン留め + permissions が job 単位 `contents: write` のみ + `persist-credentials: false` があること）
- [x] 1.3 バージョン読み取り・タグ判定・JAR 個数検証のシェル断片を、ローカルで再現できる範囲で試す（検証: `./gradlew properties -q | grep '^version:'` が値を返す・`git tag -l v0.0.3` が空・`ls build/libs/*-all.jar | wc -l` が 1）
- [x] 1.4 `build.gradle.kts` の `version` を `0.0.3-SNAPSHOT` → `0.0.3` に変更する（検証: `./gradlew shadowJar` 後に `build/libs/d1-kotlin-jdbc-driver-0.0.3-all.jar` が存在し、`-SNAPSHOT` を含む JAR が無い）
- [x] 1.5 README に Release からの JAR 取得手順（最新 Release の `-all.jar` をダウンロードして DataGrip の Custom JAR を差し替える）とバージョン運用（バージョン変更を main へ push → draft → 手動 publish）を追記する（検証: 目視レビュー）

## 2. リポジトリ設定（ユーザーの手動操作・GitHub UI）

- [ ] 2.1 リポジトリ設定で immutable release を有効化する（Settings → Releases。マージ前に実施 — design D8 / Migration Plan 2）

## 3. 実地検証（完了ゲート。main マージ後）

- [ ] 3.1 feature ブランチを main へマージし（push はユーザー）、release.yml が起動して draft release `v0.0.3` が作成されることを確認する（検証: draft に `d1-kotlin-jdbc-driver-0.0.3-all.jar` が 1 個添付・対象 SHA が マージ後の main 先頭・タグはまだ存在しない）
- [ ] 3.2 draft `v0.0.3` をユーザーが publish し、タグ `v0.0.3` が作成されること・immutable として凍結される（アセット差し替え等が拒否される）ことを確認する
- [ ] 3.3 publish 後の main への通常 push（バージョン据え置き）でワークフローがリリース処理なしで成功終了することを確認する（spec「バージョン未変更の push」シナリオの実地確認。3.4 のバージョン変更 commit より前に確認できる push があればそれで代用可）
- [ ] 3.4 `version` を `0.1.0` に上げて main へ push し、draft `v0.1.0` → publish まで一巡させてリリース運用の起点とする（design D7 / Migration Plan 4）
