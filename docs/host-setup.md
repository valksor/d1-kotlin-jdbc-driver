# ホスト側セットアップ（SSH 接続・コミット署名運用）

このリポジトリのコミット署名は「コンテナ内は未署名でコミット → push 前にホストで
一括再署名 → ユーザーが明示的に push」という運用にしている。署名鍵・GitHub 資格情報は
コンテナに置かない。この文書は、ホスト（mac）側で必要な 1 回きりのセットアップ
（SSH 接続設定を含む）と日常の運用フローをまとめたもの。

## 全体像

```
[コンテナ / Claude]  実装 → テスト → 未署名 commit（無人・何度でも）
[ホスト / ユーザー]  /resign-commits（レビュー + 一括再署名）→ git push
[GitHub]            Require signed commits ルールにより署名済みコミットのみ受理
```

守りは 3 段:

1. コンテナには署名鍵・資格情報が無い（署名も push も構造的に不可能）
2. pre-push フックが未署名コミットの push をローカルで拒否（ホスト・コンテナ共通。
   `core.hooksPath=scripts/hooks` は post-create.sh が設定する）
3. GitHub のブランチルールセット（Require signed commits）がサーバー側で強制

## 初回セットアップ

### 1. コンテナの rebuild

post-create.sh の変更（コンテナ内の署名無効化・フック設定）を反映するため、
VS Code で「Rebuild Container」を実行する。rebuild しない場合は、コンテナ内で
以下を 1 度実行しても同じ状態になる:

```bash
bash .devcontainer/post-create.sh
```

### 2. 再署名スキルの導入（mac）

```bash
cp -r host-skills/resign-commits ~/.claude/skills/
```

以後、mac 側の Claude Code セッションで `/resign-commits` が使える。
Claude を介さず直接実行する場合:

```bash
bash ~/.claude/skills/resign-commits/resign-commits.sh --check
```

### 3. VS Code の設定変更（mac）

VS Code の settings.json に以下を追加する:

```json
{
    "dev.containers.copyGitConfig": false,
    "dev.containers.gitCredentialHelperConfigLocation": "none"
}
```

- `copyGitConfig: false` — ホストの `~/.gitconfig`（署名設定・mac 固有パス）が
  コンテナへコピーされるのを止める。コンテナ側の git identity は post-create.sh が
  設定するので不足は出ない
- `gitCredentialHelperConfigLocation: "none"` — ホストの GitHub 資格情報を
  コンテナへ転送する credential helper の注入を止める。push はホストで行うため
  コンテナ側に資格情報は不要
- 注意: どちらもユーザー設定なので**他の devcontainer プロジェクトにも効く**。
  他プロジェクトでコンテナ内から push している場合は影響を確認すること

反映後、既存コンテナに注入済みの設定が残っていれば削除する（コンテナ内で実行）:

```bash
sudo git config --system --unset-all credential.helper || true
```

```bash
git config --global --unset-all credential.helper || true
```

### 4. GitHub リポジトリ公開時

リポジトリの Settings → Rules → Rulesets で、対象ブランチに
**Require signed commits** を有効化する。これがサーバー側の最終防衛線で、
未署名コミットは push しても GitHub が拒否する。

### 5. SSH 接続（コンテナへターミナルで入る）

コンテナは sshd feature（コンテナ内ポート 2222）を持ち、post-create.sh が
`~/.ssh/devcontainer_projects_key.pub` を authorized_keys に登録する。
鍵ペアが無ければ先に作る:

```bash
ssh-keygen -t ed25519 -f ~/.ssh/devcontainer_projects_key
```

ホストの `~/.ssh/config` に以下を書いておく。`Host devcontainer-*` のワイルドカードで、
`~/devcontainer_projects/<プロジェクトフォルダ名>` に置いた devcontainer プロジェクト
すべてに使い回せる（ProxyCommand が docker のラベル
`devcontainer.local_folder` から実行中コンテナを解決し、`docker exec` 経由で
コンテナ内の sshd へ `nc` で接続する。ポート公開は不要）:

```
Host devcontainer-*
    HostName localhost
    User vscode
    IdentityFile ~/.ssh/devcontainer_projects_key
    StrictHostKeyChecking no
    UserKnownHostsFile /dev/null
    LogLevel ERROR
    ProxyCommand bash -c 'proj="${1#devcontainer-}"; DOCKER="/usr/local/bin/docker"; cid=$("$DOCKER" ps -q --filter "label=devcontainer.local_folder=$HOME/devcontainer_projects/$proj" --filter status=running | head -n1); if [ -z "$cid" ]; then echo "devcontainer for $proj is not running" >&2; exit 1; fi; exec "$DOCKER" exec -i "$cid" nc localhost 2222' -- %n
```

このリポジトリへの接続（コンテナは VS Code 等で起動済みであること）:

```bash
ssh devcontainer-d1-kotlin-jdbc
```

## 日常の運用フロー

1. コンテナ内で Claude が作業し、未署名でコミットを積む
2. push したくなったら、mac 側の Claude Code で `/resign-commits` を実行
   （または上記スクリプトを直接実行）。差分レビュー → 未署名分のみ再署名
3. 内容に問題がなければ、ユーザーが明示的に `git push`

再署名は未 push コミットのハッシュを変えるため、必ず push 前に行う。
push 済みコミットは対象範囲に入らない（upstream 起点で範囲を切るため）。

## 動作確認

- コンテナ内: `git commit --allow-empty -m test` が署名なしで成功すること
  （`git log -1 --format='%G?'` が `N`）。確認後は `git reset --hard HEAD~1` で破棄
- コンテナ内: その状態で `git push` を試みると pre-push フックが拒否すること
  （remote 未設定のうちはフックまで到達しないので、remote 設定後に確認）
- ホスト: `resign-commits.sh --check` が未署名コミットを列挙すること。
  引数なし実行で `%G?` が `G` に変わること
