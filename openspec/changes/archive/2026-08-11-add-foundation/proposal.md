# Change A: Foundation (Gradle skeleton + JSON parser + D1HttpClient)

## Why

This is the first change of the Kotlin JDBC driver for Cloudflare D1 (PLAN.md §1).
Before implementing the JDBC layer (changes B/C), it establishes the three things that layer
builds on - the build and distribution skeleton, a hand-written JSON parser specialized for D1
responses, and an HTTP client with retries - and reaches a state where unit tests and PBT can
always run (PLAN.md §3 change A).

## What Changes

- New Gradle project skeleton
  - Gradle Kotlin DSL + Wrapper, Kotlin/JVM plugin, and a decided jvmTarget (PLAN.md §1 and §7.
    Decided after checking DataGrip's JBR, probably 21)
  - Shaded JAR built with the Shadow plugin, with kotlin-stdlib relocated
    (`<own package>.shaded.kotlin`), and a Gradle task that verifies the relocation
  - Test infrastructure: Kotest (FunSpec) + kotest-property + MockWebServer (not subject to the
    zero-dependency constraint)
- New hand-written minimal JSON parser/writer `internal/Json.kt` (specialized for the D1 response
  structure. PLAN.md §1 "JSON")
- New `internal/D1HttpClient.kt`: a `java.net.http.HttpClient` wrapper.
  Calls to the D1 query endpoint under `/accounts/`, a sealed class model for success/error, and
  up to 3 exponential-backoff retries on 429/5xx for read-only queries only (PLAN.md §5)
- New SQL classifier needed for the retry decision (read-only detection: SELECT/EXPLAIN/WITH)

### Non-goals (out of scope)

- JDBC interface implementations (Driver / Connection / Statement / ResultSet) → change B
- JDBC URL parsing and validation → change B (the URL format design is also settled in change B)
- DatabaseMetaData / PreparedStatement / batches / generated keys / PRAGMA interception / CI → change C
- Integration tests (connecting to a real D1) → change B and later. This change has only unit tests
  and PBT, which need no network
- Verification in DataGrip → completion gate of change C

## Capabilities

### New Capabilities

- `json-codec`: behavior of the hand-written JSON parser/writer specialized for the D1 response
  structure (the range of values parsed, handling of escapes, Unicode, and numbers, the round-trip
  property, errors on invalid input)
- `d1-http-client`: behavior of the D1 HTTP API client (request construction, authentication header,
  modeling of success and `errors[]` responses, read-only query detection and exponential-backoff
  retries on 429/5xx, baseUrl injection)
- `build-distribution`: requirements for the distributable (a single shaded JAR, kotlin-stdlib
  relocation, kotlin-stdlib as the only runtime dependency, automated relocation verification)

### Modified Capabilities

None (this is the first change, so there are no existing specs).

## Impact

- New files: `build.gradle.kts` / `settings.gradle.kts` / `gradle/` (Wrapper) /
  `src/main/kotlin/<own package>/internal/{Json,D1HttpClient}.kt` / the corresponding test code
- Dependencies: kotlin-stdlib is the only runtime dependency (PLAN.md §1). Adds
  Kotest / kotest-property / MockWebServer as test dependencies and Shadow as a build plugin
- Impact on existing code: none (this is the first source code in the repository)
- Secrets: not used by this change (only tests that need no network)
