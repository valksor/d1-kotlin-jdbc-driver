---
name: resign-commits
description: Re-sign, in one batch on the host, the unsigned commits made inside the devcontainer. Does not push. Use for requests such as "re-sign", "resign", "sign the commits again", or "check signatures before push".
---

# resign-commits

In repositories run with a devcontainer, Claude inside the container accumulates unsigned commits, and they are
re-signed on the host (the machine with the signing key) before push. This skill performs that re-signing
with a review.

## Prerequisites

- Run it in a Claude Code session on the host (the machine with the signing key).
  The bundled script refuses to run inside a container
- The working tree is clean

## Steps

1. Run `resign-commits.sh`, located in the same directory as this skill, with `--check`, and
   check the target range and the list of unsigned commits
   (for example: `bash ~/.claude/skills/resign-commits/resign-commits.sh --check`)
2. If there are no unsigned commits, report "no re-signing needed" and stop
3. If there are unsigned commits, check the changes in that range
   (`git log --stat` and, if needed, `git diff <base>..HEAD`).
   Show the user a summary of what is about to be signed and get confirmation to proceed.
   Re-signing vouches for the content with the user's key, so never skip this confirmation
4. Once approved, run `resign-commits.sh` without arguments (drop `--check`)
5. Report the result (that all commits are now signed)

## Prohibited

- **Do not run `git push`**. The user pushes explicitly.
  This skill is responsible only up to re-signing, and stops here to prevent unintended publication
- If re-signing fails, do not work around it with `--no-verify` or by disabling signing. Report the failure as is

## Notes

- The base is detected automatically: upstream, or else the merge-base with main / master.
  To use a different base, pass a commit as the first argument
- Re-signing changes the hashes of unpushed commits (already signed commits are skipped)
- If the target range contains a merge commit, the script stops for safety.
  In that case, narrow the range or handle it manually
