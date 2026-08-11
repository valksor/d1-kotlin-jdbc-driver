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

# OpenSpec CLI（Node.js は devcontainer feature で導入済み）
npm install -g @fission-ai/openspec@latest
