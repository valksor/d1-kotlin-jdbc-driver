# release-publishing delta spec

## Purpose

CI でビルドした shaded JAR を GitHub Release として公開するプロセスの要件 —
リリース候補の検出条件（タグ不存在方式）、draft 作成と検証、手動 publish、
immutable release による不変性、ワークフローの権限衛生 — を定義する。

## ADDED Requirements

### Requirement: リリース候補の検出（タグ不存在方式）

リリースワークフローは main ブランチへの push を契機に、ビルド定義
（`build.gradle.kts`）に宣言されたバージョン `<version>` を読み取り、
タグ `v<version>` の存否でリリース要否を判定しなければならない（MUST）。
タグが既に存在する場合、ワークフローはリリース処理を行わず正常終了
しなければならない（MUST）。バージョン文字列に `-SNAPSHOT` 等の
プレリリースサフィックスを含む運用はしない（バージョンは `X.Y.Z` 形式で
宣言され、タグ・Release 名・JAR ファイル名と一致する）（MUST）。

#### Scenario: バージョン未変更の push

- **WHEN** タグ `v<version>` が既に存在する状態で main へ push する
- **THEN** ワークフローはリリース処理（ビルド成果物の公開・draft 作成）を行わず成功で終了する

#### Scenario: バージョンが上がった push

- **WHEN** `build.gradle.kts` の `version` を未リリースの値に変更して main へ push する
- **THEN** ワークフローはリリース処理に進む

### Requirement: 検証済みビルドからの draft release 作成

リリース処理は、テスト（`test`）と配布物検証付きビルド（`shadowJar`）が
成功した成果物のみを公開対象としなければならない（MUST）。公開前に
成果物ディレクトリの JAR がちょうど 1 個であることを検証し、0 個または
複数の場合はリリースを作成せず失敗しなければならない（MUST）。
作成する Release は draft（公開前状態）であり（MUST）、タグ名 `v<version>`・
JAR の添付・自動生成リリースノートを持ち、対象コミットはワークフローを
起動した push のコミット SHA に固定されなければならない（MUST）。

#### Scenario: 正常な draft 作成

- **WHEN** 未リリースのバージョンで main へ push し、テストとビルドが成功する
- **THEN** タグ名 `v<version>` の draft release が作成され、shaded JAR が 1 個添付され、対象コミットが当該 push の SHA を指す

#### Scenario: テスト失敗時

- **WHEN** テストまたはビルドが失敗する
- **THEN** draft release は作成されない

#### Scenario: 成果物が特定できない場合

- **WHEN** ビルド成果物の JAR が 0 個または複数存在する
- **THEN** ワークフローは失敗し、draft release は作成されない

### Requirement: draft の作り直し

同一バージョンの draft release が既に存在する状態でリリース処理が走った場合、
既存 draft を削除して最新のビルド成果物で作り直さなければならない（MUST）。
draft はタグを作成しないため、この削除にタグの掃除を伴ってはならない
（publish 済み Release とそのタグに触れてはならない）（MUST NOT）。

#### Scenario: draft が残っている状態での再 push

- **WHEN** draft `v<version>` が存在する状態で、同じバージョンのまま main へ push する
- **THEN** 旧 draft は削除され、新しい push の SHA と成果物で draft が作り直される

### Requirement: 手動 publish と immutable release による不変性

draft から Release への publish は人間の手動操作でなければならず（MUST）、
ワークフローが自動で publish してはならない（MUST NOT）。リポジトリは
immutable release を有効化し、publish 済み Release のタグ付け替え・削除、
アセットの追加・差し替え・削除が GitHub によって拒否される状態でなければ
ならない（MUST）。publish 済みリリースに問題が見つかった場合の修正手段は
「バージョンを上げて新しいリリースを出す」ことのみとする。

#### Scenario: publish 前の draft

- **WHEN** draft release の内容に問題を見つける
- **THEN** draft は自由に破棄でき、破棄してもタグ・公開済み成果物に影響しない

#### Scenario: publish 後の変更試行

- **WHEN** publish 済み Release のアセット差し替えまたはタグ削除を試みる
- **THEN** GitHub が操作を拒否する

### Requirement: ワークフローの権限衛生

リリースワークフローはリポジトリシークレットなしで完走しなければならない
（MUST。統合テストは接続情報の不在で自動スキップされる — `build-distribution`
の既存要件）。ワークフローの permissions は job 単位の最小権限とし、
Release 作成を行う job 以外に `contents: write` を与えてはならない（MUST NOT）。
checkout はクレデンシャルを残さない設定でなければならない（MUST）。
CI・リリースの全ワークフローで、外部 actions の参照はコミット SHA への
ピン留めでなければならない（MUST）。

#### Scenario: シークレットなしでの完走

- **WHEN** リポジトリシークレットが未設定の環境でリリースワークフローが走る
- **THEN** テスト（統合テストはスキップ）・ビルド・draft 作成まで成功する

#### Scenario: actions 参照の検査

- **WHEN** `.github/workflows/` 配下の全ワークフローの `uses:` 行を検査する
- **THEN** すべての外部 actions がコミット SHA（40 桁 16 進）で参照されている
