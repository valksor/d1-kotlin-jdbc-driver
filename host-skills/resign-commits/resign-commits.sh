#!/usr/bin/env bash
set -euo pipefail

usage() {
    cat <<'USAGE'
Usage: resign-commits.sh [--check] [<base>]

Re-signs only the unsigned commits on the current branch.
Does not push (the user runs git push explicitly).

  --check   do not re-sign; only list the signature status of the target commits
  <base>    base commit of the range to re-sign. Defaults to upstream, or else
            the merge-base with main / master
USAGE
}

check_only=false
base=""
for arg in "$@"; do
    case "$arg" in
        --check) check_only=true ;;
        -h|--help) usage; exit 0 ;;
        *) base="$arg" ;;
    esac
done

# By design only the host has the signing key, so refuse to run inside a container
if [ -f /.dockerenv ] || [ -n "${REMOTE_CONTAINERS:-}" ] || [ "${GIT_CONFIG_KEY_0:-}" = "commit.gpgsign" ]; then
    echo "error: run this script on the host that has the signing key (it cannot run inside a container)" >&2
    exit 1
fi

git rev-parse --is-inside-work-tree >/dev/null

if [ -n "$(git status --porcelain)" ]; then
    echo "error: the working tree is not clean. Commit or stash first" >&2
    exit 1
fi

if [ -z "$base" ]; then
    if git rev-parse --abbrev-ref --symbolic-full-name '@{upstream}' >/dev/null 2>&1; then
        base=$(git rev-parse '@{upstream}')
    else
        for b in main master; do
            if git rev-parse --verify --quiet "$b" >/dev/null \
                && [ "$(git rev-parse "$b")" != "$(git rev-parse HEAD)" ]; then
                base=$(git merge-base HEAD "$b")
                break
            fi
        done
    fi
fi

if [ -z "$base" ]; then
    echo "error: cannot determine the base of the re-signing range. Pass the base commit as an argument" >&2
    exit 1
fi

if [ -n "$(git rev-list --merges "$base..HEAD")" ]; then
    echo "error: the target range contains a merge commit. This range cannot be re-signed automatically" >&2
    exit 1
fi

echo "Target range: $(git rev-parse --short "$base")..HEAD (commits whose %G? is N will be re-signed)"
git log --format='%h %G? %s' "$base..HEAD"

total_count=$(git rev-list --count "$base..HEAD")
unsigned_count=$(git log --format='%G?' "$base..HEAD" | grep -c '^N$' || true)

if [ "$total_count" -eq 0 ]; then
    echo "No target commits"
    exit 0
fi
if [ "$unsigned_count" -eq 0 ]; then
    echo "All commits are already signed. No re-signing needed"
    exit 0
fi
echo "Unsigned commits: ${unsigned_count} / ${total_count}"

if $check_only; then
    exit 0
fi

git rebase "$base" --exec 'test "$(git log -1 --format=%G?)" != N || git commit --amend --no-edit -S'

if git log --format='%G?' "$base..HEAD" | grep -q '^N$'; then
    echo "error: unsigned commits remain after re-signing" >&2
    exit 1
fi

echo "Re-signing complete:"
git log --format='%h %G? %s' "$base..HEAD"
echo "Nothing was pushed. Check the content, then run git push explicitly"
