# build-distribution Specification

## Purpose

Defines the requirements for the driver's distribution artifact (a single shaded JAR): the runtime
dependency constraint, the relocation of kotlin-stdlib, and its automated verification. It guarantees
that loading the JAR as a Custom JAR into a Kotlin-based host such as DataGrip causes no stdlib conflicts.

## Requirements

### Requirement: Runtime dependency constraint

The driver's only runtime dependency MUST be kotlin-stdlib.
Other runtime dependencies MUST NOT be added. Test dependencies and
build-time plugins are not subject to this constraint (PLAN.md §1).

#### Scenario: Checking the dependencies

- **WHEN** the resolved runtime dependencies of the build (runtimeClasspath) are inspected
- **THEN** they contain no artifacts other than kotlin-stdlib (and what it bundles)

### Requirement: Shaded JAR generation and relocation

The build MUST be able to produce a single shaded JAR. The JAR bundles
the driver and kotlin-stdlib, and the kotlin-stdlib classes MUST be
relocated under the driver's own package
(`<own package>.shaded.kotlin`).
Classes directly under `kotlin/` MUST NOT
remain in the JAR (PLAN.md §1).

#### Scenario: Contents of the shaded JAR

- **WHEN** the shaded JAR is built and its entries are listed
- **THEN** the driver classes and classes under `<own package>/shaded/kotlin/` exist, and there are no class entries starting with `kotlin/`

#### Scenario: Reference from the host

- **WHEN** the shaded JAR is built
- **THEN** the output is a single JAR in `build/libs/` inside the repository, and the host side (DataGrip) can reference it as a file

### Requirement: Automated relocation verification

The build MUST provide a task that automatically verifies that relocation succeeded.
The verification scans the entries of the shaded JAR and MUST fail the build
when it detects a relocation leak (such as classes directly under `kotlin/`).

#### Scenario: Detecting a relocation leak

- **WHEN** the verification task runs while the relocation configuration is broken
- **THEN** the task fails and reports the offending entries

#### Scenario: Passing in the normal case

- **WHEN** the verification task runs against a correctly relocated shaded JAR
- **THEN** the task succeeds

### Requirement: Bundling the ServiceLoader registration file

The distribution (shaded JAR) MUST contain `META-INF/services/java.sql.Driver`, and its content
is the fully qualified name of this driver's `java.sql.Driver` implementation class.
Building the shaded JAR (relocation and merging) MUST NOT lose this file
or leave a class name that no longer matches the actual class
because of relocation.

#### Scenario: Registration file in the JAR

- **WHEN** the shaded JAR is built and the content of `META-INF/services/java.sql.Driver` is checked
- **THEN** the file exists, and the class with the listed fully qualified name exists in the same JAR

#### Scenario: Driver discovery from the JAR

- **WHEN** only the shaded JAR is on the classpath and `java.sql.Driver` implementations are enumerated with ServiceLoader
- **THEN** exactly one instance of this driver is found

### Requirement: Test execution without a network

Unit tests and property-based tests MUST always be runnable without external network access
or secrets (environment variables)
(this assumes dependencies are already fetched; the initial dependency download is excluded).
Integration tests that connect to a real D1 database MUST be enabled or disabled automatically
based on the presence of the connection environment variable (`CLOUDFLARE_API_TOKEN`).
In an environment without the variable,
integration tests MUST NOT fail and turn the build red.

#### Scenario: Running tests offline

- **WHEN** the test task runs in an environment without Cloudflare connection settings (environment variables)
- **THEN** all unit tests and property-based tests run, integration tests are skipped, and the task succeeds

#### Scenario: Running tests with connection settings

- **WHEN** the test task runs in an environment with Cloudflare connection settings
- **THEN** the integration tests also run
