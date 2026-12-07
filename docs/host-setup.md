# Host-Side Setup (SSH Connection and Commit Signing)

Commit signing in this repository works as follows: "commit unsigned inside the container → re-sign in one batch on
the host before push → the user pushes explicitly". Signing keys and GitHub credentials are not placed in the
container. This document covers the one-time setup needed on the host (mac), including the SSH connection
settings, and the day-to-day workflow.

## Overview

```
[container / Claude]  implement → test → unsigned commit (unattended, any number of times)
[host / user]         /resign-commits (review + batch re-sign) → git push
[GitHub]              the Require signed commits rule accepts only signed commits
```

Three layers of protection:

1. The container has no signing key or credentials (signing and pushing are structurally impossible)
2. The pre-push hook rejects pushing unsigned commits locally (on both host and container;
   post-create.sh sets `core.hooksPath=scripts/hooks`)
3. The GitHub branch ruleset (Require signed commits) enforces it on the server side

## Initial Setup

### 1. Rebuild the Container

To apply the changes in post-create.sh (disabling signing inside the container and setting up the hook),
run "Rebuild Container" in VS Code. If you do not rebuild, running the following once inside the container
gives the same state:

```bash
bash .devcontainer/post-create.sh
```

### 2. Install the Re-signing Skill (mac)

```bash
cp -r host-skills/resign-commits ~/.claude/skills/
```

After that, `/resign-commits` is available in Claude Code sessions on the mac.
To run it directly without Claude:

```bash
bash ~/.claude/skills/resign-commits/resign-commits.sh --check
```

### 3. Change VS Code Settings (mac)

Add the following to VS Code's settings.json:

```json
{
    "dev.containers.copyGitConfig": false,
    "dev.containers.gitCredentialHelperConfigLocation": "none"
}
```

- `copyGitConfig: false`: stops the host's `~/.gitconfig` (signing settings, mac-specific paths)
  from being copied into the container. post-create.sh sets the git identity on the container side,
  so nothing is missing
- `gitCredentialHelperConfigLocation: "none"`: stops injection of the credential helper that forwards
  the host's GitHub credentials into the container. Pushing happens on the host, so the container
  needs no credentials
- Note: both are user settings, so **they also affect other devcontainer projects**.
  If you push from inside a container in another project, check the impact

After applying them, remove any settings already injected into the existing container (run inside the container):

```bash
sudo git config --system --unset-all credential.helper || true
```

```bash
git config --global --unset-all credential.helper || true
```

### 4. When Publishing the GitHub Repository

In the repository's Settings → Rules → Rulesets, enable
**Require signed commits** for the target branch. This is the final server-side line of defense:
GitHub rejects unsigned commits even if they are pushed.

### 5. SSH Connection (Terminal into the Container)

The container has the sshd feature (port 2222 inside the container), and post-create.sh registers
`~/.ssh/devcontainer_projects_key.pub` in authorized_keys.
If you do not have the key pair yet, create it first:

```bash
ssh-keygen -t ed25519 -f ~/.ssh/devcontainer_projects_key
```

Put the following in the host's `~/.ssh/config`. The `Host devcontainer-*` wildcard can be reused for every
devcontainer project placed in `~/devcontainer_projects/<project folder name>`
(ProxyCommand resolves the running container from the docker label
`devcontainer.local_folder` and connects through `docker exec` with `nc`
to sshd inside the container. No port publishing is needed):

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

Connecting to this repository (the container must already be running, for example from VS Code):

```bash
ssh devcontainer-d1-kotlin-jdbc
```

## Day-to-Day Workflow

1. Claude works inside the container and accumulates unsigned commits
2. When you want to push, run `/resign-commits` in Claude Code on the mac
   (or run the script above directly). Review the diff → re-sign only the unsigned commits
3. If the content is fine, the user runs `git push` explicitly

Re-signing changes the hashes of unpushed commits, so always do it before pushing.
Pushed commits are not in the target range (the range starts at upstream).

## Verification

- Inside the container: `git commit --allow-empty -m test` succeeds without a signature
  (`git log -1 --format='%G?'` is `N`). After checking, discard it with `git reset --hard HEAD~1`
- Inside the container: in that state, an attempted `git push` is rejected by the pre-push hook
  (with no remote configured the hook is never reached, so check after setting up the remote)
- Host: `resign-commits.sh --check` lists the unsigned commits.
  Running it without arguments changes `%G?` to `G`
