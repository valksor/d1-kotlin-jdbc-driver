## ADDED Requirements

### Requirement: Bundling the ServiceLoader registration file

The distributable (shaded JAR) MUST contain `META-INF/services/java.sql.Driver`, and its content
MUST be the fully qualified name of this driver's `java.sql.Driver` implementation class.
Shaded JAR generation (relocation and merging) MUST NOT lose this file, and relocation MUST NOT make
the class name disagree with the actual class.

#### Scenario: Registration file in the JAR

- **WHEN** the shaded JAR is built and the content of `META-INF/services/java.sql.Driver` is checked
- **THEN** the file exists, and the class with the listed fully qualified name exists in the same JAR

#### Scenario: Discovering the driver from the JAR

- **WHEN** only the shaded JAR is on the classpath and `java.sql.Driver` is enumerated with ServiceLoader
- **THEN** exactly 1 instance of this driver is discovered

## MODIFIED Requirements

### Requirement: Test execution without network

Unit tests and property-based tests MUST always be runnable without external network access or
secrets (environment variables)
(this refers to an environment where dependencies are already fetched; the first dependency download
is not covered).
Integration tests that connect to a real D1 MUST be enabled and disabled automatically according to
the presence of the connection information environment variable (`CLOUDFLARE_API_TOKEN`).
Integration tests MUST NOT fail and turn the build red in an environment without the environment
variable.

#### Scenario: Running tests offline

- **WHEN** the test task runs in an environment without Cloudflare connection information (environment variables)
- **THEN** all unit tests and property-based tests run, integration tests are skipped, and the task succeeds

#### Scenario: Running tests with connection information

- **WHEN** the test task runs in an environment where Cloudflare connection information is set
- **THEN** the integration tests also run
