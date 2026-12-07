# build-distribution delta spec

## Purpose

Defines the requirements that the driver distributable (a single shaded JAR) must satisfy -
constraints on runtime dependencies, relocation of kotlin-stdlib, and automated verification of it.
It guarantees that loading the driver as a Custom JAR into a Kotlin-based host such as DataGrip
does not cause stdlib conflicts.

## ADDED Requirements

### Requirement: Runtime dependency constraint

kotlin-stdlib MUST be the only runtime dependency of the driver.
Other runtime dependencies MUST NOT be added. Test dependencies and build-time plugins are not
subject to this constraint (PLAN.md §1).

#### Scenario: Checking dependencies

- **WHEN** the resolved runtime dependencies of the build (runtimeClasspath) are checked
- **THEN** no artifacts other than kotlin-stdlib (and what ships with it) are included

### Requirement: Shaded JAR generation and relocation

The build MUST be able to produce a single shaded JAR. The JAR bundles the driver itself and
kotlin-stdlib, and the kotlin-stdlib classes MUST be relocated under the driver's own package
(`<own package>.shaded.kotlin`). Classes directly under `kotlin/` MUST NOT remain in the JAR
(PLAN.md §1).

#### Scenario: Shaded JAR contents

- **WHEN** the shaded JAR is built and its entry list is checked
- **THEN** the driver classes and classes under `<own package>/shaded/kotlin/` exist, and there are no class entries starting with `kotlin/`

#### Scenario: Reference from the host

- **WHEN** the shaded JAR is built
- **THEN** the output is placed as a single JAR in `build/libs/` inside the repository, where the host side (DataGrip) can reference it as a file

### Requirement: Automated relocation verification

The build MUST provide a task that automatically verifies whether relocation succeeded.
The verification MUST scan the entries of the shaded JAR and fail the build if it detects anything
that was not relocated (such as classes directly under `kotlin/`).

#### Scenario: Detecting missed relocation

- **WHEN** the verification task runs while the relocation settings are broken
- **THEN** the task fails and reports the offending entries

#### Scenario: Passing when correct

- **WHEN** the verification task runs against a correctly relocated shaded JAR
- **THEN** the task succeeds

### Requirement: Test execution without network

Unit tests and property-based tests MUST always be runnable without external network access or
secrets (environment variables)
(this refers to an environment where dependencies are already fetched; the first dependency download
is not covered).

#### Scenario: Running tests offline

- **WHEN** the test task runs in an environment without Cloudflare connection information (environment variables)
- **THEN** all unit tests and property-based tests run, and anything equivalent to integration tests either does not exist or is skipped automatically
