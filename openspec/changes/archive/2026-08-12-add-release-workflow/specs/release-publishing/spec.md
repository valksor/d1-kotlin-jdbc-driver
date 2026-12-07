# release-publishing delta spec

## Purpose

Defines the requirements of the process that publishes the shaded JAR built in CI as a GitHub
Release - the detection condition for release candidates (tag absence method), draft creation and
verification, manual publish, immutability through immutable releases, and permission hygiene of the
workflows.

## ADDED Requirements

### Requirement: Detecting release candidates (tag absence method)

The release workflow MUST, on a push to the main branch, read the version `<version>` declared in the
build definition (`build.gradle.kts`) and decide whether a release is needed by whether the tag
`v<version>` exists.
When the tag already exists, the workflow MUST exit normally without release processing. Version
strings with prerelease suffixes such as `-SNAPSHOT` MUST NOT be used (the version is declared in
`X.Y.Z` form and matches the tag, the Release name, and the JAR file name).

#### Scenario: Push without a version change

- **WHEN** pushing to main while the tag `v<version>` already exists
- **THEN** the workflow exits successfully without release processing (publishing build artifacts, creating a draft)

#### Scenario: Push with a bumped version

- **WHEN** `version` in `build.gradle.kts` is changed to an unreleased value and pushed to main
- **THEN** the workflow proceeds to release processing

### Requirement: Creating a draft release from a verified build

Release processing MUST publish only artifacts for which the tests (`test`) and the build with
distributable verification (`shadowJar`) succeeded. Before publishing, it MUST verify that there is
exactly 1 JAR in the artifact directory, and with 0 or several it MUST fail without creating a
release.
The Release created MUST be a draft (not yet published), with the tag name `v<version>`, the JAR
attached, and automatically generated release notes, and its target commit MUST be pinned to the
commit SHA of the push that triggered the workflow.

#### Scenario: Normal draft creation

- **WHEN** pushing to main with an unreleased version and the tests and build succeed
- **THEN** a draft release with tag name `v<version>` is created, 1 shaded JAR is attached, and the target commit points to the SHA of that push

#### Scenario: Test failure

- **WHEN** the tests or the build fail
- **THEN** no draft release is created

#### Scenario: Artifact cannot be identified

- **WHEN** there are 0 or several build artifact JARs
- **THEN** the workflow fails and no draft release is created

### Requirement: Recreating drafts

When release processing runs while a draft release of the same version already exists, it MUST delete
the existing draft and recreate it with the latest build artifacts.
A draft does not create a tag, so this deletion MUST NOT involve tag cleanup
(published Releases and their tags must not be touched).

#### Scenario: Re-push while a draft remains

- **WHEN** pushing to main with the same version while draft `v<version>` exists
- **THEN** the old draft is deleted, and the draft is recreated with the SHA and artifacts of the new push

### Requirement: Manual publish and immutability through immutable releases

Publishing from draft to Release MUST be a manual operation by a human, and the workflow MUST NOT
publish automatically. The repository MUST have immutable releases enabled, so that GitHub rejects
retagging or deleting the tag of a published Release, and adding, replacing, or deleting its assets.
When a problem is found in a published release, the only way to fix it is "bump the version and make
a new release".

#### Scenario: Draft before publishing

- **WHEN** a problem is found in the content of a draft release
- **THEN** the draft can be discarded freely, and discarding it does not affect tags or published artifacts

#### Scenario: Attempting changes after publishing

- **WHEN** replacing an asset or deleting the tag of a published Release is attempted
- **THEN** GitHub rejects the operation

### Requirement: Permission hygiene of the workflows

The release workflow MUST complete without repository secrets
(integration tests are skipped automatically when connection information is absent - an existing
requirement of `build-distribution`). Workflow permissions are least privilege per job, and
`contents: write` MUST NOT be given to any job other than the one that creates the Release.
checkout MUST be configured not to leave credentials behind.
In all CI and release workflows, references to external actions MUST be pinned to commit SHAs.

#### Scenario: Completing without secrets

- **WHEN** the release workflow runs in an environment with no repository secrets configured
- **THEN** the tests (integration tests skipped), build, and draft creation succeed

#### Scenario: Inspecting action references

- **WHEN** the `uses:` lines of all workflows under `.github/workflows/` are inspected
- **THEN** every external action is referenced by commit SHA (40-digit hex)
