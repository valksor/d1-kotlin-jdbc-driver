# add-release-workflow Proposal

## Why

With changes A-C complete, the driver has reached practical use in DataGrip, but the only means of
distribution is "manually reference a JAR built locally with `./gradlew shadowJar`". So that users
(for the time being, the author) can get a verifiable JAR from a stable URL, set up a mechanism that
publishes the shaded JAR built in CI as a GitHub Release.
Releases assume immutable releases (a setting in which GitHub rejects changing or deleting the tag
and assets after publish), giving tamper resistance and verifiable provenance to "a binary loaded
into other people's IDEs".

## What Changes

- Create a new release workflow `release.yml` (triggered by push to main):
  - Read `version` from `build.gradle.kts`, and **do nothing if the tag `v<version>` already
    exists** (tag absence method. Forgetting to bump the version is silent, but that is accepted as
    the safe behavior "nothing happens until you bump it")
  - If there is no tag, run test + shadowJar, verify that there is **exactly 1** artifact JAR, and
    then create a **draft release**
    (JAR attached, `--generate-notes`, pinned with `--target` to the SHA of the workflow run)
  - If a draft of the same version already exists, delete it and recreate it with the latest SHA
    (a draft does not create a tag, so no tag cleanup is needed)
  - Publish is a manual gate performed by a human in the GitHub UI. The tag is created at publish
    time, and the release is frozen as an immutable release
- Drop the `-SNAPSHOT` convention from version notation. First check that the workflow works with
  `0.0.3`, and raise it to `0.1.0` after confirming that it runs well
- Make action references in `ci.yml` / `release.yml` uniformly **pinned to commit SHAs**
- `release.yml` needs no secrets (integration tests are skipped automatically when
  `CLOUDFLARE_API_TOKEN` is absent - per the existing `build-distribution` requirement). permissions
  are least privilege per job (`contents: write` only for the job that creates the release), and
  checkout uses `persist-credentials: false`
- Record in the tasks that enabling immutable releases in the repository settings is a manual
  operation on GitHub (it cannot be configured from a workflow)

## Capabilities

### New Capabilities

- `release-publishing`: the conditions for creating a versioned Release (tag absence method), the
  draft + manual publish operation, artifact verification (1 JAR, pinned SHA), immutability premised
  on immutable releases, hygiene requirements for workflow permissions and pinning

### Modified Capabilities

(None - the requirements of `build-distribution` (JAR contents, verification, test gate) are not
changed. release.yml only calls those existing Gradle tasks)

## Impact

- Added: `.github/workflows/release.yml`
- Changed: `.github/workflows/ci.yml` (only SHA pinning of actions. The job structure is unchanged)
- Changed: `version` in `build.gradle.kts` (`0.0.3-SNAPSHOT` → `0.0.3`, then `0.1.0` after verification)
- Changed: `README.md` (add the procedure for getting the JAR from a Release)
- Manual operation: enable immutable releases in the repository settings (GitHub UI).
  Publishing a draft is also done in the GitHub UI every time
- No changes to runtime code (`src/`)

## Non-goals

- **Publishing to Maven Central / JetBrains Marketplace, etc.**: distribution is GitHub Release only
- **Introducing CHANGELOG.md or automatic changelog patching**: GitHub's automatic generation
  (`--generate-notes`) is enough for release notes (for the time being the only user is the author)
- **A workflow that continuously checks pinning with pinact, etc.**: active development is not
  expected from here on, so do not add mechanisms to depend on (pinning itself is done)
- **A SNAPSHOT-based release trigger**: unnecessary because the tag absence method was adopted
- **Automatic detection of a forgotten version bump**: if it happens often, handle it operationally
  with AI skills or the like
