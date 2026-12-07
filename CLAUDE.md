# CLAUDE.md

A JDBC driver for Cloudflare D1 written in Kotlin (MIT license, new implementation).
[PLAN.md](PLAN.md) is authoritative for the overall plan and the settled design decisions.
Development is spec-driven with OpenSpec (`/opsx:*` commands). The standing conventions are
also recorded in `context:` in `openspec/config.yaml`.

## Most important rule: never copy code from reference/

Everything under `reference/` is a read-only clone of reference implementations (the d1-jdbc-driver projects by afkfish / isaac-mcfadyen).

- **Copying code, comments, or identifier names is completely forbidden, whatever the license**
- Make no exceptions such as "it is short" or "this part has a permissive license"
- You may read and understand only design ideas and behavioral specifications (retry conditions, PRAGMA interception,
  internal table exclusion, mapping between meta fields and the JDBC API, and so on). Always write code from scratch
- `reference/` is gitignored. Do not include it in commits

## Environment

- Work inside the devcontainer (JDK 21 + Node). Use the Gradle Wrapper (`./gradlew`)
- Connection settings are the environment variables `CLOUDFLARE_ACCOUNT_ID` / `CLOUDFLARE_API_TOKEN` /
  `CLOUDFLARE_D1_DATABASE_ID` (propagated from `/tmp/d1-secrets.env` through `.bashrc`)
- **Never put secret values in echo output, logs, test code, or commits**
- Integration tests are gated automatically on the presence of `CLOUDFLARE_API_TOKEN` (Kotest `enabledIf`).
  The real DB `d1-jdbc-driver-test` is a disposable DB in an account dedicated to integration tests, and
  you may create and drop tables freely. Give test tables the `it_` prefix and drop them in teardown
- The token is an Account API Token. The driver implementation uses only the D1 API under `/accounts/` and
  does not call `/user/*` endpoints (PLAN.md §4-3)
- **Commit unsigned** (the container has no signing key. Commits are re-signed in one batch before push with the
  host-side `/resign-commits` skill. See [docs/host-setup.md](docs/host-setup.md) for details).
  **Do not run `git push`** (the user does it explicitly)

## README maintenance

`README.md` is the canonical README. Edit it directly in plain, technically precise English.

## Build and test

- Unit tests + PBT: `./gradlew test` (can always run; no network needed)
- Distribution: `./gradlew shadowJar` → `build/libs/*-all.jar` (the host's DataGrip reads it.
  Do not move `build/` to a volume)
- After shadowJar, verify relocation (no classes directly under `kotlin/` remain in the JAR)

## Design essentials (see PLAN.md §4–5 for details)

- The only runtime dependency is kotlin-stdlib. Adding a new runtime dependency is forbidden
  (test dependencies and build plugins are out of scope)
- JDBC URL: `jdbc:cloudflare:d1://<database_id>` / user=account_id / password=API token.
  Do not design the token to be part of the URL
- Delegate unimplemented JDBC methods with `by` so they throw `SQLFeatureNotSupportedException`.
  Register the driver through ServiceLoader only
