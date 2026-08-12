# add-release-workflow — 設計

## Context

change A〜C 完了時点で、ビルド・検証は `ci.yml`（全ブランチ push + PR で
test / verifyRuntimeDependencies / shadowJar）が担い、配布物の要件は
`build-distribution` spec が定義済み。リリース（バージョン付き公開）の仕組みは
存在しない（動機は proposal.md、要件は `release-publishing` delta spec を正とする）。

参考にしたのは作者自身の thinkAmi/railroads（IntelliJ Platform Plugin Template 由来の
Build + Release 2 ワークフロー構成）。ただし railroads は「Marketplace 公開」という
後段があるための複雑さ（draft 再作成時のタグ掃除ガード・changelog patch PR 等）を
持つ。本リポジトリは GitHub Release 自体が最終配布先なので、大幅に簡素化できる。
コードは転記せず、考え方（draft を承認ゲートにする・成果物個数の検証・
`--target` での SHA 固定・SHA ピン留め等の衛生）のみ取り込む。

## Goals / Non-Goals

**Goals:**

- main への push だけを契機に、バージョン変更 = リリース候補となる単純な運用
- publish までの全段階（draft）で人間が確認・破棄できる
- immutable release 前提でも詰まない手順（publish 後に触る操作を持たない）
- ワークフローの供給網衛生（SHA ピン留め・最小権限・シークレット不要）

**Non-Goals:**

- proposal の Non-goals に同じ（Maven Central / CHANGELOG.md / pinact /
  上げ忘れ検知の自動化）
- ci.yml のジョブ構成変更（ピン留め以外は触らない）

## Decisions

### D1: リリース検出はタグ不存在方式（SNAPSHOT 方式は不採用）

main への push ごとに `version` を読み、`v<version>` タグが無ければリリース候補と
する。SNAPSHOT サフィックスの付け外し（リリースごとに commit 2 回）と比べ、
commit 1 回で完結する。バージョン上げ忘れは「何も起きない」に倒れる
（沈黙するが安全側。多発時は AI スキル等の運用でカバー — proposal 参照）。

バージョンの読み取りは `./gradlew properties` 経由とする。grep より重いが、
ビルド定義の書き方（単一代入か否か等）に依存しない。リリース候補でない push でも
Gradle セットアップが走るコストは許容する（同じ push で ci.yml も走っており、
リポジトリの活動頻度も低い）。

### D2: draft + 手動 publish（自動 publish は不採用）

immutable release では publish が不可逆のため、publish 前に人間が内容を確認できる
draft を挟む。修正したい場合は draft を破棄すればよく、**draft はタグを作らない**
（タグは publish 時に、draft 作成時に記録した対象 SHA へ作られる）ため、
破棄にタグ掃除が要らない。railroads の draft 削除 + タグ削除ガード群は
この性質により丸ごと不要。

同一バージョンの draft が残っている状態での再 push は「削除して作り直し」とする
（draft は常に最新の main のビルドを指す）。

### D3: リリースノートは GitHub 自動生成（`--generate-notes`）

利用者は当面作者本人のみで、changelog 基盤（CHANGELOG.md・gradle-changelog-plugin）
の導入コストに見合わない。初回リリースのノートは全履歴の列挙になりうるが許容する。

### D4: release.yml は自己完結の 1 ワークフロー・1 job 構成

ci.yml の成果物を受け渡す構成にせず、release.yml 内で test + shadowJar を
実行し直す。job も分割しない（railroads の build / test / verify / releaseDraft
分割は Marketplace 検証や成果物受け渡しのためのもので、ここでは job 間
artifact 受け渡しの複雑さが増えるだけ）。トリガーは
`on: push: branches: [main]` のみ。同一 push で ci.yml と二重にビルドが走るが、
リリース候補判定（タグ存在チェック）を job 冒頭に置き、非候補時は
ビルド前に終了することで通常 push のコストを抑える。

### D5: 衛生設定は railroads 方式を最初から適用

- 全 actions をコミット SHA でピン留め（ci.yml も本 change で揃える。
  ピン留めの継続検査 = pinact ワークフローは導入しない — proposal Non-goals）
- `actions/checkout` は `persist-credentials: false`
- permissions は workflow 全体を `contents: read` とし、release job のみ
  `contents: write`（D4 で 1 job のため、実質 workflow 単位の `contents: write`
  だが、宣言は job 側に置き意図を明示する）
- draft 作成・削除は runner 同梱の `gh` CLI + `GITHUB_TOKEN` で行う
  （追加シークレット・追加 actions を持たない）

### D6: JAR 個数の検証は publish 経路の必須ガード

immutable release では publish 後にアセットを直せないため、「`build/libs/` の
`*-all.jar` がちょうど 1 個」を draft 作成前に検証し、0 個・複数個は失敗させる
（`build-distribution` の「単一 JAR」要件を、リリース経路でも機械検証する位置づけ）。

### D7: バージョンは 0.0.3 で試行し、そのまま初回リリースとする（2026-08-12 改訂）

`0.0.3-SNAPSHOT` → `0.0.3` に変更して本 change を main へマージし、初回の
ワークフロー実行〜draft publish までを実地検証する。

当初は確認後に `0.1.0` へ上げ直して 2 回目のリリースを運用の起点とする計画
だったが、0.0.3 の試行（ワークフロー実行〜draft 作成）が一発で成功したため、
**0.1.0 への引き上げは行わず 0.0.3 を初回リリースとして publish する**
（ユーザー判断・2026-08-12）。次のリリースから通常運用（バージョンを上げて
main へ push）に入る。

### D8: immutable release の有効化はリポジトリ設定（手動・ホスト側）

GitHub の Settings → Releases での有効化はワークフローからは行えないため、
ユーザーの手動操作としてタスクに明記する。有効化は publish 済みの既存
Release に遡及しないが、本リポジトリには既存 Release が無いので考慮不要。

## Risks / Trade-offs

- [バージョン上げ忘れでリリースが黙って作られない] → 仕様として許容
  （安全側）。多発するなら運用（AI スキル）で検知を足す（proposal Non-goals）
- [publish 後に成果物の不具合が発覚しても差し替え不可] → D6 の個数検証 +
  draft 段階での人間の確認で予防し、それでも漏れたらバージョンを上げて出し直す
- [SHA ピン留めの更新が手動になる（pinact なし・Dependabot なし）] → 開発頻度が
  低く actions も少数（checkout / setup-java / setup-gradle 程度）なので、
  必要時に手で上げる運用で足りると判断
- [release.yml は本物の main push でしか end-to-end 検証できない] → マージ前は
  構文・静的確認（YAML 構文、`uses:` の SHA 形式、gh コマンドのドライラン可能な
  範囲）に留め、実地検証を完了ゲートに含める（D7 の 0.0.3 試行がその場）
- [初回リリースの自動生成ノートが全履歴列挙になる] → 許容（D3）。気になる場合は
  draft の本文を publish 前に手で編集できる（immutable が凍結するのはタグと
  アセットで、本文はあとから編集可能）

## Migration Plan

1. feature ブランチ上で release.yml 追加・ci.yml ピン留め・version 0.0.3 化・
   README 追記を実装
2. ユーザーがリポジトリ設定で immutable release を有効化（マージ前に済ませる）
3. main へマージ（push はユーザー） → release.yml が初回実行され draft v0.0.3 が
   できるはず → ユーザーが内容確認して publish
4. （2026-08-12 改訂）0.1.0 への引き上げは行わない（D7）。publish 後の通常 push で
   「タグ既存 → リリース処理なしで成功終了」を確認して完了とする
5. 問題があれば draft を破棄し、ワークフローを修正して再 push（タグは未作成なので
   何度でもやり直せる）

ロールバック: release.yml の削除で機能ごと撤去できる。publish 済み Release は
immutable のため残るが、実害はない。

## Open Questions

なし（DataGrip への JAR 更新手順は README 追記の範囲で扱う）。
