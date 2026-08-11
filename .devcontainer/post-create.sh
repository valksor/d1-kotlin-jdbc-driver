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

# SSH ログインシェルへの環境変数の伝播（containerEnv が伝わらない環境への保険）
if ! grep -q 'd1-secrets' ~/.bashrc; then
    {
        echo 'export CLAUDE_CONFIG_DIR=/home/vscode/.claude'
        echo '[ -f /tmp/d1-secrets.env ] && set -a && . /tmp/d1-secrets.env && set +a'
    } >> ~/.bashrc
fi

# コンテナ内では git 署名を行わない（署名鍵はホスト側のみ。push 前にホストの resign-commits で再署名する）
if ! grep -q 'GIT_CONFIG_KEY_0' ~/.bashrc; then
    {
        echo 'export GIT_CONFIG_COUNT=1'
        echo 'export GIT_CONFIG_KEY_0=commit.gpgsign'
        echo 'export GIT_CONFIG_VALUE_0=false'
    } >> ~/.bashrc
fi

# VS Code の gitconfig コピーを無効化した環境でもコミットできるよう identity を明示
git config --global user.name "thinkAmi"
git config --global user.email "1299734+thinkAmi@users.noreply.github.com"

# 未署名コミットの push を拒否するフック（.git/config 共有によりホスト側でも有効になる）
git config core.hooksPath scripts/hooks

# テレメトリの無効化（OpenSpec + DO_NOT_TRACK 準拠ツール全般。containerEnv が伝わらない SSH セッションへの保険）
if ! grep -q 'OPENSPEC_TELEMETRY' ~/.bashrc; then
    {
        echo 'export OPENSPEC_TELEMETRY=0'
        echo 'export DO_NOT_TRACK=1'
    } >> ~/.bashrc
fi

# OpenSpec CLI（Node.js は devcontainer feature で導入済み）
npm install -g @fission-ai/openspec@latest

# 環境変数が伝わらない起動経路への保険として設定ファイルでも無効化
openspec config set telemetry.enabled false
