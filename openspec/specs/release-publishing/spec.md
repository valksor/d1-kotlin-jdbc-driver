# release-publishing Specification

## Purpose

Defines the requirements for publishing the shaded JAR built in CI as a GitHub Release: the condition
for detecting a release candidate (release-absence method), the rolling nightly prerelease, draft creation
and verification, manual publish, protection of published releases, and workflow permission hygiene.

## Requirements

### Requirement: Detecting release candidates (release-absence method)

Triggered by a push to the master branch, the release workflow MUST read the version `<version>`
declared in the build definition (`build.gradle.kts`) and decide whether a versioned draft is needed
by whether a published Release for `v<version>` exists (an existing draft does not count).
When the published Release already exists, the workflow MUST NOT create or change a versioned draft.
When the tag `v<version>` exists without a published Release (for example a tag copied into a fork), the
workflow MUST build and verify the JAR from the commit that tag points to and create the draft on that
existing tag, so the attached JAR always matches the tag.
When the Release or tag lookup fails for any reason other than "not found", the workflow MUST fail
without creating a draft.
Version strings with pre-release suffixes
such as `-SNAPSHOT` are not used (the version is declared in `X.Y.Z`
form and matches the tag, Release name and JAR file name) (MUST).

#### Scenario: Push without a version change

- **WHEN** master is pushed while a published Release for `v<version>` already exists
- **THEN** the workflow finishes successfully without creating or changing a versioned draft (the nightly is still updated)

#### Scenario: Tag without a published Release

- **WHEN** master is pushed while the tag `v<version>` exists but has no published Release
- **THEN** a draft is created on that tag with a JAR built and tested from the tag's commit

#### Scenario: Push with a version bump

- **WHEN** `version` in `build.gradle.kts` is changed to an unreleased value and pushed to master
- **THEN** the workflow proceeds to release processing

### Requirement: Rolling nightly prerelease

Every push to master MUST build and verify the shaded JAR and publish it as the single prerelease
with tag name `nightly`, replacing the previous nightly Release and moving the `nightly` tag to the SHA
of that push. The nightly MUST be marked as a prerelease and MUST NOT be marked as the latest Release.
No other tag is created per push. A started run MUST NOT be cancelled by a newer push, so a run is never
stopped between deleting and recreating the nightly (a newer push may replace a run that has not started).

#### Scenario: Ordinary push to master

- **WHEN** master is pushed and the tests and build succeed
- **THEN** the `nightly` prerelease is recreated with exactly one shaded JAR, and its tag points to the SHA of that push

#### Scenario: Build failure on master

- **WHEN** the tests or the build fail
- **THEN** the existing nightly is left unchanged (it is only deleted after a verified build)

### Requirement: Creating a draft release from a verified build

Release processing MUST publish only artifacts for which the tests (`test`) and the build with
distribution verification (`shadowJar`) succeeded. Before publishing,
it verifies that there is exactly one JAR in the artifact directory, and when there are zero
or several it MUST fail without creating a release.
The created Release is a draft (unpublished) (MUST), has the tag name `v<version>`,
the attached JAR and auto-generated release notes. When the tag `v<version>` does not exist yet, its
target commit MUST be pinned to the commit SHA of the push that triggered the workflow. When the tag
already exists, the draft MUST reuse that tag unchanged and the attached JAR MUST be built from the commit
the tag points to (see "Detecting release candidates").

#### Scenario: Normal draft creation

- **WHEN** an unreleased version without a tag is pushed to master and the tests and build succeed
- **THEN** a draft release with tag name `v<version>` is created, one shaded JAR is attached, and the target commit points to the SHA of that push

#### Scenario: Test failure

- **WHEN** the tests or the build fail
- **THEN** no draft release is created

#### Scenario: Artifact cannot be identified

- **WHEN** there are zero or several build artifact JARs
- **THEN** the workflow fails and no draft release is created

### Requirement: Recreating drafts

When release processing runs while a draft release for the same version already exists,
the existing draft MUST be deleted and recreated with the latest build artifacts.
A draft does not create a tag, so this deletion MUST NOT involve tag cleanup
(published Releases and their tags must not be touched).

#### Scenario: Pushing again while a draft remains

- **WHEN** master is pushed with the same version while the draft `v<version>` exists
- **THEN** the old draft is deleted and the draft is recreated from a new build (targeting the new push's SHA, or reusing the existing tag as described in "Creating a draft release from a verified build")

### Requirement: Manual publish and protection of published releases

Publishing a versioned draft as a Release MUST be a manual human action,
and the workflow MUST NOT publish a versioned Release automatically. The workflow MUST NOT retag,
delete, or change the assets of a published versioned Release.
Immutable releases MUST stay disabled for the repository, because they would block replacing the nightly.
When a problem is found in a published release, the only way to fix it
is to bump the version and issue a new release.

#### Scenario: Draft before publishing

- **WHEN** a problem is found in the content of a draft release
- **THEN** the draft can be discarded freely, and discarding it does not affect tags or published artifacts

#### Scenario: Attempted change after publishing

- **WHEN** the workflow runs while a published Release for `v<version>` exists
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
- **THEN** tests (integration tests skipped), build, nightly publication and draft creation all succeed

#### Scenario: Inspecting action references

- **WHEN** the `uses:` lines of all workflows under `.github/workflows/` are inspected
- **THEN** every external action is referenced by commit SHA (40 hex digits)
