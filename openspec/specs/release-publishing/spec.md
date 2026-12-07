# release-publishing Specification

## Purpose

Defines the requirements for publishing the shaded JAR built in CI as a GitHub Release: the condition
for detecting a release candidate (release-absence method), the rolling nightly prerelease, automatic
publishing of verified versioned releases, protection of published releases, and workflow permission hygiene.

## Requirements

### Requirement: Detecting release candidates (release-absence method)

Triggered by a push to the master branch, the release workflow MUST read the version `<version>`
declared in the build definition (`build.gradle.kts`) and decide whether a versioned Release is needed
by whether a published Release for `v<version>` exists (an existing draft does not count).
When the published Release already exists, the workflow MUST NOT create or change a versioned Release.
When the tag `v<version>` exists without a published Release (for example a tag copied into a fork), the
workflow MUST check that the tagged commit is contained in master (and fail otherwise), then build and
verify the JAR from the commit that tag points to and publish the Release on that existing tag, so the attached JAR always matches the tag.
When the Release or tag lookup fails for any reason other than "not found", the workflow MUST fail
without creating a Release.
Version strings with pre-release suffixes
such as `-SNAPSHOT` are not used, and the workflow MUST fail when the version is not in `X.Y.Z` form (the version is declared in `X.Y.Z`
form and matches the tag, Release name and JAR file name) (MUST).

#### Scenario: Push without a version change

- **WHEN** master is pushed while a published Release for `v<version>` already exists
- **THEN** the workflow finishes successfully without creating or changing a versioned Release (the nightly is still updated)

#### Scenario: Tag without a published Release

- **WHEN** master is pushed while the tag `v<version>` exists but has no published Release
- **THEN** a Release is published on that tag with a JAR built and tested from the tag's commit

#### Scenario: Push with a version bump

- **WHEN** `version` in `build.gradle.kts` is changed to an unreleased value and pushed to master
- **THEN** the workflow publishes the Release `v<version>`

### Requirement: Rolling nightly prerelease

Every push to master MUST build and verify the shaded JAR and publish it as the single prerelease
with tag name `nightly`, replacing the previous nightly Release and moving the `nightly` tag to the SHA
of that push. The nightly MUST be marked as a prerelease and MUST NOT be marked as the latest Release.
Its JAR MUST be named `d1-kotlin-jdbc-driver-nightly-all.jar` (no version number), so it is not
mistaken for a versioned release.
No other tag is created per push. A started run MUST NOT be cancelled by a newer push, so a run is never
stopped between deleting and recreating the nightly (a newer push may replace a run that has not started).

#### Scenario: Ordinary push to master

- **WHEN** master is pushed and the tests and build succeed
- **THEN** the `nightly` prerelease is recreated with exactly one shaded JAR, and its tag points to the SHA of that push

#### Scenario: Build failure on master

- **WHEN** the tests or the build fail
- **THEN** the existing nightly is left unchanged (it is only deleted after a verified build)

### Requirement: Publishing a versioned release from a verified build

Release processing MUST publish only artifacts for which the tests (`test`) and the build with
distribution verification (`shadowJar`) succeeded. Before publishing,
it verifies that there is exactly one JAR in the artifact directory, and when there are zero
or several it MUST fail without creating a release.
The Release has the tag name `v<version>`, the attached JAR and auto-generated release notes, and is
published by the workflow without a manual step (MUST). It MUST be uploaded as a draft first and
published only after the JAR is attached, so a failed upload never leaves a published Release without
its JAR. The workflow MUST NOT force the Latest mark; GitHub assigns it by version.
When the tag `v<version>` does not exist yet, the target commit MUST be pinned to the commit SHA of the
push that triggered the workflow. When the tag already exists, the Release MUST reuse that tag unchanged
and the attached JAR MUST be built from the commit the tag points to (see "Detecting release candidates").

#### Scenario: Normal release

- **WHEN** an unreleased version without a tag is pushed to master and the tests and build succeed
- **THEN** a published Release `v<version>` is created with one shaded JAR, and its tag points to the SHA of that push

#### Scenario: Test failure

- **WHEN** the tests or the build fail
- **THEN** no Release is created

#### Scenario: Artifact cannot be identified

- **WHEN** there are zero or several build artifact JARs
- **THEN** the workflow fails and no Release is created

### Requirement: Removing leftover drafts

When release processing runs while a draft release for the same version exists (for example from a
failed earlier run), the draft MUST be deleted before the Release is created.
A draft does not create a tag, so this deletion MUST NOT involve tag cleanup
(published Releases and their tags must not be touched).

#### Scenario: Leftover draft from a failed run

- **WHEN** master is pushed with an unpublished version while the draft `v<version>` exists
- **THEN** the draft is deleted and the Release is published from the new build

### Requirement: Protection of published releases

The workflow MUST NOT retag, delete, or change the assets of a versioned Release that was already published
before the current run. Publishing the draft that the current run created is the normal publish step and
is not a change to a published Release.
Immutable releases MUST stay disabled for the repository, because they would block replacing the nightly.
When a problem is found in a published release, the only way to fix it
is to bump the version and issue a new release.

#### Scenario: Push after publishing

- **WHEN** the workflow runs while a Release for `v<version>` was already published before this run
- **THEN** the workflow does not modify that Release, its tag or its assets

### Requirement: Workflow permission hygiene

The release workflow MUST complete without repository secrets
(integration tests are skipped automatically when connection settings are absent: an existing
requirement of `build-distribution`). Workflow permissions are least privilege per job, and
`contents: write` MUST NOT be granted to any job other than the one that creates the Release.
checkout MUST be configured not to persist credentials.
In all CI and release workflows, references to external actions MUST be pinned
to a commit SHA.

#### Scenario: Completing without secrets

- **WHEN** the release workflow runs in an environment with no repository secrets configured
- **THEN** tests (integration tests skipped), build, nightly publication and release publication all succeed

#### Scenario: Inspecting action references

- **WHEN** the `uses:` lines of all workflows under `.github/workflows/` are inspected
- **THEN** every external action is referenced by commit SHA (40 hex digits)
