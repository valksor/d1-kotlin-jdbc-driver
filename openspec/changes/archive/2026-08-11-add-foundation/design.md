# Change A: Foundation - Design

## Context

The repository has no source code yet (see proposal.md for the motivation, and PLAN.md §1 and §5
for the settled premises). This change builds the Gradle skeleton, the JSON codec, and the D1 HTTP
client, so that the JDBC layer of change B can sit on top of the `internal/` package. The three
delta specs (`json-codec` / `d1-http-client` / `build-distribution`) are the source of truth for
requirements.

## Goals / Non-Goals

**Goals:**

- A development loop in which `./gradlew test` is always green without network or secrets
- A distribution pipeline in which `./gradlew shadowJar` + the relocation verification task pass
  automatically
- A settled shape for the internal API that change B uses (JSON value model, D1 query result model,
  client)

**Non-Goals:**

- Exposing or implementing `java.sql.*` types (converting exceptions to SQLException is also change B)
- The D1 `/raw` endpoint, the Sessions API, and query parameter settings (future candidates in
  PLAN.md §4-4)
- CI configuration (change C)

## Decisions

### D1. Base package name = `dev.valksor.d1jdbc` (originally decided under the previous owner's name on 2026-08-11; renamed later)

Following the policy that the author name is expressed in the package name (PLAN.md §4-1), the base
package is `dev.valksor.d1jdbc`. The relocation target is `dev.valksor.d1jdbc.shaded.kotlin`.
The alternatives considered were `com.github.valksor.d1jdbc` / `io.github.valksor.d1jdbc`
(suited to publishing on Maven Central), but they were rejected because there is no plan to publish.

### D2. jvmTarget = 21 [verified on a real installation 2026-08-11]

`Runtime version: 21.0.9+10-b1163.94 aarch64` was observed on a real installation of the consuming
IDE (WebStorm, which bundles Database Tools), which settles on JBR 21
(as PLAN.md §1 expected. JetBrains IDEs of the same generation ship the same JBR major, so DataGrip
and others have the same value). Kotlin uses the latest stable version, and Gradle is pinned to the
latest stable version through the Wrapper. The concrete versions are checked at apply time and
pinned in the version catalog (`gradle/libs.versions.toml`).

### D3. Shadow plugin (com.gradleup.shadow) + two groups of relocations

kotlin-stdlib has `org.jetbrains:annotations` as a transitive runtime dependency, so relocation
covers not only `kotlin.**` → `dev.valksor.d1jdbc.shaded.kotlin.**` but also the annotation
packages, such as `org.jetbrains.**` / `org.intellij.**` → `...shaded.org.jetbrains.**`.
The verification task (`verifyShadowRelocation`) runs after shadowJar, scans the JAR entries, and
fails if there is even one class entry starting with `kotlin/`, `org/jetbrains/`, or `org/intellij/`
(it is hooked to `shadowJar` rather than added to `check`, to keep the always-on unit test run
separate from verification of the distributable).

### D4. JSON value model = sealed interface + Long/Double distinction

Values are represented by a sealed hierarchy (object / array / string / number / bool / null)
instead of `Map<String, Any?>`. Reasons: (a) mapping D1 row values correctly to JDBC
getLong/getDouble/getString requires keeping "integer or real" from the JSON stage onward (the
number rules in spec `json-codec`), and (b) `when` exhaustiveness checking applies (consistent with
the sealed class policy in PLAN.md §5).
A number without a decimal point or exponent that fits in a Long becomes a Long; anything else
becomes a Double.
The parser is recursive descent and reads the whole string in one pass. It throws a dedicated
exception that carries the position.
The alternative (kotlinx.serialization) is not allowed because it adds a runtime dependency
(PLAN.md §1).

### D5. D1HttpClient is synchronous, results are sealed, transport errors are exceptions

JDBC is a synchronous API, so the client uses `HttpClient.send()` and does not go asynchronous.
API-level results (when an HTTP response was received and could be interpreted) are returned as a
sealed type: `success(rows, meta) / API error(code, message)`.
Connection failures, timeouts, and uninterpretable responses are represented by internal exceptions
(including a type for retry exhaustion), and converting them to SQLException is the responsibility
of change B. meta holds the `changes` / `last_row_id` / `rows_read` / `rows_written` / `duration`
values returned by D1 as nullable fields (to tolerate missing fields).

### D6. Retries = fixed-schedule exponential backoff + injected sleep

Only read-only queries are retried, up to 3 times, on 429/5xx (PLAN.md §5). The base backoff is
250ms → 500ms → 1000ms; tests replace the sleep function through constructor injection so that no
real time is spent. 429/5xx is decided from the status before the response body is interpreted (so
the retry decision works even when the error body is not JSON).

### D7. Read-only detection: inspect the body of a WITH statement for DML [minor deviation from PLAN.md, approved in review 2026-08-11]

PLAN.md §5 says that "statements starting with SELECT/EXPLAIN/WITH are read-only", but SQLite allows
DML with a CTE, such as `WITH cte AS (...) DELETE FROM ...`, so treating WITH as unconditionally
read-only **risks automatically retrying a write statement and executing it twice**.
Therefore, only for statements starting with WITH, the statement is treated as not read-only if an
INSERT / UPDATE / DELETE / REPLACE keyword appears in it (a conservative decision: wrongly treating
a statement as not read-only only reduces retries, which is the safe side). Keywords are matched on
word boundaries, excluding string literals and comments. Statements starting with SELECT / EXPLAIN
remain read-only as before.

### D8. Test layout

- PBT (kotest-property): JSON round trip (any value → write → parse → equal), escapes, surrogates,
  boundary numbers, nesting depth, and the SQL classifier (variations of case, comments, and
  whitespace). When a counterexample appears, the shrunk result is pinned as an example test
  (PLAN.md §6-1)
- Example tests (Kotest FunSpec + MockWebServer): success, `errors[]`, 429→success,
  5xx×4 (exhaustion), no retry for INSERT, verification of the authentication header and request
  body, no token leakage
- MockWebServer is added only as an OkHttp-family test dependency (it does not appear in
  runtimeClasspath - verified automatically by the dependency constraint scenario in spec
  `build-distribution`)

## Risks / Trade-offs

- [A bug in the hand-written JSON parser affects every feature] → treat the PBT round-trip property
  as the most important test, and pin counterexamples as example tests to prevent regressions
- [Relocation may break Kotlin metadata (`@Metadata`, `kotlin_builtins`, etc.)] →
  the driver is called from a Java (JDBC) host, so the policy is not to use reflection-based Kotlin
  features; problems are detected by the verification task plus a smoke test of the shaded JAR (the
  run with the JAR on the classpath is ultimately covered by the DataGrip check in change C)
- [Hardcoded backoff values] → room is left to externalize them later through query parameter
  settings (PLAN.md §4-4), but constants are enough for this change
- [The conservative decision for WITH statements loses retry opportunities for read-only CTE
  queries] → only retries are lost; correctness is not affected. Accepted (D7)

## Open Questions

- Adding jitter to the backoff and honoring the `Retry-After` header: deferred in this change
  because they can be added later without changing the behavior spec (consider in change C or later
  if needed)
- Concrete versions of Kotest / MockWebServer / Kotlin / Gradle: pin the latest stable versions at
  apply time in the version catalog (no effect on the specs)

> Names and external references were updated after this change was archived.
