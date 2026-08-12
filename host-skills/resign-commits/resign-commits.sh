#!/usr/bin/env bash
set -euo pipefail

usage() {
    cat <<'USAGE'
Usage: resign-commits.sh [--check] [<base>]

現在のブランチのコミットのうち、未署名のものだけを署名し直す。
push は行わない（push はユーザーが明示的に実行する）。

  --check   再署名は行わず、対象コミットの署名状態の一覧だけを表示する
  <base>    再署名範囲の起点コミット。省略時は upstream、それも無ければ
            main / master との merge-base を使う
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

# 署名鍵はホストにしか無い設計のため、コンテナ内での実行は拒否する
if [ -f /.dockerenv ] || [ -n "${REMOTE_CONTAINERS:-}" ] || [ "${GIT_CONFIG_KEY_0:-}" = "commit.gpgsign" ]; then
    echo "error: このスクリプトは署名鍵のあるホスト側で実行してください（コンテナ内では実行できません）" >&2
    exit 1
fi

git rev-parse --is-inside-work-tree >/dev/null

if [ -n "$(git status --porcelain)" ]; then
    echo "error: 作業ツリーが clean ではありません。commit または stash してから実行してください" >&2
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
    echo "error: 再署名範囲の起点を特定できません。起点コミットを引数で指定してください" >&2
    exit 1
fi

if [ -n "$(git rev-list --merges "$base..HEAD")" ]; then
    echo "error: 対象範囲にマージコミットが含まれています。この範囲は自動再署名できません" >&2
    exit 1
fi

echo "対象範囲: $(git rev-parse --short "$base")..HEAD（%G? が N のコミットを再署名します）"
git log --format='%h %G? %s' "$base..HEAD"

total_count=$(git rev-list --count "$base..HEAD")
unsigned_count=$(git log --format='%G?' "$base..HEAD" | grep -c '^N$' || true)

if [ "$total_count" -eq 0 ]; then
    echo "対象コミットがありません"
    exit 0
fi
if [ "$unsigned_count" -eq 0 ]; then
    echo "すべてのコミットが署名済みです。再署名は不要です"
    exit 0
fi
echo "未署名コミット: ${unsigned_count} / ${total_count} 件"

if $check_only; then
    exit 0
fi

git rebase "$base" --exec 'test "$(git log -1 --format=%G?)" != N || git commit --amend --no-edit -S'

if git log --format='%G?' "$base..HEAD" | grep -q '^N$'; then
    echo "error: 再署名後も未署名コミットが残っています" >&2
    exit 1
fi

echo "再署名が完了しました:"
git log --format='%h %G? %s' "$base..HEAD"
echo "push は行っていません。内容を確認のうえ、明示的に git push を実行してください"
