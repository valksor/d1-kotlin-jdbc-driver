#!/usr/bin/env bash
set -eux

# SSH 接続の準備（nc は ProxyCommand の `nc localhost 2222` で必要）
sudo apt-get update
sudo apt-get install -y netcat-openbsd
mkdir -p ~/.ssh
chmod 700 ~/.ssh
touch ~/.ssh/authorized_keys
if ! grep -qFf /tmp/devcontainer_projects_key.pub ~/.ssh/authorized_keys; then
    cat /tmp/devcontainer_projects_key.pub >> ~/.ssh/authorized_keys
fi
chmod 600 ~/.ssh/authorized_keys

# named volume の所有者調整
sudo chown -R "$(whoami)" ~/.claude ~/.gradle

# 環境変数の伝播（containerEnv が伝わらない環境への保険）。
# .bashrc 冒頭の「非対話シェルなら即 return」ガードより前に挿入しないと、
# 非対話シェル（Claude のコマンド実行等）に届かないため、末尾追記ではなく先頭挿入にする
if ! grep -q 'devcontainer-env-begin' ~/.bashrc; then
    cat > /tmp/bashrc-env-header <<'HEADER'
# devcontainer-env-begin（非対話シェルにも届くよう interactivity ガードより前に置く）
export CLAUDE_CONFIG_DIR=/home/vscode/.claude
[ -f /tmp/d1-secrets.env ] && set -a && . /tmp/d1-secrets.env && set +a
export GIT_CONFIG_COUNT=1
export GIT_CONFIG_KEY_0=commit.gpgsign
export GIT_CONFIG_VALUE_0=false
export OPENSPEC_TELEMETRY=0
export DO_NOT_TRACK=1
# devcontainer-env-end
HEADER
    cat /tmp/bashrc-env-header ~/.bashrc > /tmp/bashrc-merged
    mv /tmp/bashrc-merged ~/.bashrc
    rm -f /tmp/bashrc-env-header
fi

# VS Code の gitconfig コピーを無効化した環境でもコミットできるよう identity を明示
git config --global user.name "thinkAmi"
git config --global user.email "1299734+thinkAmi@users.noreply.github.com"

# 未署名コミットの push を拒否するフック（.git/config 共有によりホスト側でも有効になる）
git config core.hooksPath scripts/hooks

# OpenSpec CLI（Node.js は devcontainer feature で導入済み）
npm install -g @fission-ai/openspec@latest

# 環境変数が伝わらない起動経路への保険として設定ファイルでも無効化
openspec config set telemetry.enabled false
