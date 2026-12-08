# Change A: Foundation - Tasks

## 1. Gradle skeleton

- [x] 1.1 Check DataGrip's JBR version and decide jvmTarget (design D2. Probably 21. Record the finding in design.md)
- [x] 1.2 Introduce the Gradle Wrapper and create `settings.gradle.kts` / `build.gradle.kts` / `gradle/libs.versions.toml` (`rootProject.name = "d1-kotlin-jdbc"` (naming policy in PLAN.md §1, basis of the JAR name), Kotlin/JVM plugin + the decided jvmTarget. The container has no Gradle installation, so to generate the Wrapper, temporarily download and extract the distribution zip from services.gradle.org and run `gradle wrapper` (the download source has been confirmed reachable). Verify: `./gradlew help` succeeds)
- [x] 1.3 Add the test dependencies (Kotest FunSpec / kotest-property / MockWebServer) to the version catalog, and confirm that `./gradlew test` is green with one sample test
- [x] 1.4 Create the directory skeleton `src/main/kotlin/.../internal/` for the base package `dev.valksor.d1jdbc` (the name settled by the review)

## 2. JSON codec (spec: json-codec)

- [x] 2.1 Write the example tests first: parsing (D1 response shapes, escapes, surrogates, numeric boundaries, 100 levels of nesting) and failure cases for invalid input (truncated, trailing garbage) (verify: `./gradlew test` is red at this point)
- [x] 2.2 Implement the sealed model of JSON values and the recursive descent parser (Long/Double rules, exceptions with position information. Verify: the tests from 2.1 are green)
- [x] 2.3 Implement the writer (escaping of `"`, `\`, and control characters. Verify: the example tests for writing are green)
- [x] 2.4 Add PBT: round trip of any value (write → parse → equal), generators for string escapes and numeric boundaries (verify: `./gradlew test` green. If a counterexample appears, pin the shrunk result as an example test)

## 3. SQL classifier (spec: read-only detection in d1-http-client)

- [x] 3.1 Write the example tests first: variations of comments, whitespace, and case, SELECT/EXPLAIN/WITH, DML with a CTE (`WITH ... DELETE`, etc.), write statements
- [x] 3.2 Implement the classifier (the conservative decision in design D7. Verify: the tests from 3.1 are green)
- [x] 3.3 Add PBT: the classification stays stable for generated input combining keywords, whitespace, and comments (verify: `./gradlew test` green)

## 4. D1HttpClient (spec: d1-http-client)

- [x] 4.1 Write example tests with MockWebServer first: request construction (URL path, Bearer header, JSON body), rows/meta of a success response, `errors[]`, uninterpretable response, 429→success (2 sends), exhaustion after 5xx×4 (4 sends), no retry for INSERT (1 send), the string form of a failure does not contain the token
- [x] 4.2 Implement the sealed model of D1 query results (success/API error) and the internal exception types (including retry exhaustion)
- [x] 4.3 Implement D1HttpClient itself (synchronous send, baseUrl injection, sleep injection, exponential-backoff retries. Verify: all tests from 4.1 are green)

## 5. Shaded JAR and relocation (spec: build-distribution)

- [x] 5.1 Introduce the Shadow plugin and configure relocation (`kotlin.**` / `org.jetbrains.**` / `org.intellij.**` → `dev.valksor.d1jdbc.shaded.**`) (verify: `./gradlew shadowJar` produces `build/libs/*-all.jar`)
- [x] 5.2 Implement the relocation verification task `verifyShadowRelocation` and hook it to shadowJar (verify: `./gradlew shadowJar` green. Also confirm that it fails when the relocation settings are temporarily removed, then restore them)
- [x] 5.3 Add a test or task that verifies runtimeClasspath contains only kotlin-stdlib and its transitive dependencies (verify: the task/test is green. MockWebServer and the like have not leaked into runtime)

## 6. Completion gate (PLAN.md §3 change A)

- [x] 6.1 `./gradlew test` fully green (confirmed by running without network or secret environment variables)
- [x] 6.2 `./gradlew shadowJar` green + visually inspect the JAR entry list and confirm there are no classes directly under `kotlin/`
- [x] 6.3 Confirm that `openspec validate add-foundation --strict` passes, and commit the whole set of changes

> Names and external references were updated after this change was archived.
