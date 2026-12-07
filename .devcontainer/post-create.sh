#!/usr/bin/env bash
set -eux

# Prepare SSH access (ProxyCommand's `nc localhost 2222` needs nc)
sudo apt-get update
sudo apt-get install -y netcat-openbsd
mkdir -p ~/.ssh
chmod 700 ~/.ssh
touch ~/.ssh/authorized_keys
if ! grep -qFf /tmp/devcontainer_projects_key.pub ~/.ssh/authorized_keys; then
    cat /tmp/devcontainer_projects_key.pub >> ~/.ssh/authorized_keys
fi
chmod 600 ~/.ssh/authorized_keys

# Fix named volume ownership
sudo chown -R "$(whoami)" ~/.claude ~/.gradle

# Propagate environment variables (a fallback where containerEnv does not reach).
# This must be inserted before the "return if non-interactive" guard at the top of .bashrc, otherwise
# non-interactive shells (such as Claude's command runs) miss it, so prepend instead of appending
if ! grep -q 'devcontainer-env-begin' ~/.bashrc; then
    cat > /tmp/bashrc-env-header <<'HEADER'
# devcontainer-env-begin (placed before the interactivity guard so non-interactive shells get it too)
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

# Set the identity explicitly so commits work even with VS Code's gitconfig copy disabled
git config --global user.name "thinkAmi"
git config --global user.email "1299734+thinkAmi@users.noreply.github.com"

# Hook that rejects pushing unsigned commits (also active on the host through the shared .git/config)
git config core.hooksPath scripts/hooks

# OpenSpec CLI (Node.js is installed by the devcontainer feature)
npm install -g @fission-ai/openspec@latest

# Also disable through the config file, for launch paths where the environment variables do not reach
openspec config set telemetry.enabled false
