# Change B: One vertical JDBC slice - Tasks

## 1. Applying the review of the URL specification

- [x] 1.1 Apply the user's review results for design.md §1 (JDBC URL specification) and the decisions marked [needs review] (D3 conflicting credentials = error, D5 `setAutoCommit(false)` = exception) to design.md, and state what was approved and what changed (if there are changes, also update the affected specs and confirm that `openspec validate add-jdbc-core --strict` passes)

## 2. Parsing connection settings (spec: jdbc-driver-connection)

- [x] 2.1 Write the example tests first: subprotocol detection (case, null, other drivers' URLs), UUID validation of database_id (valid, non-UUID, empty, wrong digit count), extra path, query string, URL with a user info part (verify: `./gradlew test` is red at this point)
- [x] 2.2 Write the example tests first: property resolution (`user`/`password` only, `accountId`/`apiToken` only, both matching, both conflicting, missing token, missing account_id, unknown key `baseURL`, default and override of `baseUrl`)
- [x] 2.3 Implement a pure function that turns URL + Properties into connection settings (account_id / database_id / apiToken / baseUrl), and an internal error type representing failure (design D2 and D3. Verify: 2.1 and 2.2 are green)
- [x] 2.4 Add PBT: generated UUIDs are accepted with variations in case and trailing slash, and any non-UUID string is always rejected (verify: `./gradlew test` green)

## 3. Exception conversion (spec: jdbc-error-mapping)

- [x] 3.1 Add the HTTP status code to `D1QueryResult.Failure` and have `D1HttpClient` set it (design D7. Verify: the existing `D1HttpClientTest` stays green and the example test for status propagation is green)
- [x] 3.2 Write the example tests first: the mapping of each cause → exception subclass + SQLState + vendor code + cause (401/403, single and multiple `errors[]`, retry exhaustion, transport failure, uninterpretable response, invalid URL format)
- [x] 3.3 Implement the functions that convert internal exceptions and `D1QueryResult.Failure` into the `SQLException` family (the table in design §1-3 and the decision order in D7. Verify: 3.2 is green)
- [x] 3.4 Add tests that exception messages and `toString` do not contain the token or the response body (verify: `./gradlew test` green)

## 4. Delegation foundation for unimplemented methods (spec: jdbc-error-mapping)

- [x] 4.1 Implement in `internal/` the delegate classes in which every method of `Connection` / `Statement` / `ResultSet` / `ResultSetMetaData` throws `SQLFeatureNotSupportedException` (`0A000`, with a message containing the interface name + method name) (design D6. Verify: it compiles and the tests calling representative methods are green)
- [x] 4.2 Add tests that the delegates are unimplemented: representative unsupported methods (creating a scrollable ResultSet, `getMetaData()`, etc.) fail with `0A000` and do not return null or 0 (verify: `./gradlew test` green)

## 5. Driver and registration (spec: jdbc-driver-connection / build-distribution)

- [x] 5.1 Write the example tests first: truth values of `acceptsURL`, `connect()` returning null for other drivers' URLs, `08001` for invalid URLs meant for this driver, `jdbcCompliant()` = false, version reporting
- [x] 5.2 Implement `D1Driver` and add `src/main/resources/META-INF/services/java.sql.Driver` (verify: 5.1 is green)
- [x] 5.3 Add a test that `DriverManager.getDriver("jdbc:cloudflare:d1://<UUID>")` returns this driver without explicit class loading (verify: `./gradlew test` green)

## 6. Connection (spec: jdbc-driver-connection)

- [x] 6.1 Write the example tests first (MockWebServer): `connect()` sends no requests at all, `isValid()` sends `SELECT 1` and returns true/false (success, authentication error, connection failure, closed, negative timeout), idempotent close, `createStatement()` on a closed connection throws, the autoCommit query and `0A000` for `setAutoCommit(false)` / `commit()` / `rollback()`
- [x] 6.2 Implement `D1Connection` (override `createStatement` / `close` / `isClosed` / `isValid` / the autoCommit family on top of the delegation foundation. design D4 and D5. Verify: 6.1 is green)
- [x] 6.3 Implement and test cascading close, which also closes unclosed statements and result sets when the connection is closed (verify: `./gradlew test` green)

## 7. Statement / ResultSet (spec: jdbc-statement-resultset)

- [x] 7.1 Write the example tests first (MockWebServer): `executeQuery` with rows and with 0 rows, `executeUpdate` with and without `meta.changes`, true/false of `execute()` and `getResultSet` / `getUpdateCount` / `getMoreResults`, exceptions on D1 errors
- [x] 7.2 Write the example tests first: the ResultSet cursor (initial position, end, access before advancing), column specification (1-based, out of range, column name case, nonexistent column name, duplicate column names), all cases of the type conversion table, NULL and updating of `wasNull()`, `0A000` for JSON array values
- [x] 7.3 Implement `D1ResultSet` and `D1ResultSetMetaData` (column count, column names, labels) (design D8. Verify: 7.2 is green)
- [x] 7.4 Implement `D1Statement` (the result set decision of design D9 and the lenient handling of D10. Verify: 7.1 is green)
- [x] 7.5 Lifecycle tests and implementation: closing the statement closes the result set, replacement on re-execution, execution on a closed statement throws (verify: `./gradlew test` green)
- [x] 7.6 Add PBT for type conversion: for any JSON scalar value, types that can be retrieved yield a matching value without exceptions, and types that cannot be retrieved throw (verify: `./gradlew test` green)

## 8. Distributable (spec: build-distribution)

- [x] 8.1 Add a task or test that verifies `META-INF/services/java.sql.Driver` remains in the shaded JAR and that the listed class exists in the same JAR (verify: `./gradlew shadowJar` green. Also confirm that it fails when the service file is temporarily removed, then restore it)
- [x] 8.2 Confirm that ServiceLoader enumeration with only the shaded JAR on the classpath discovers exactly 1 instance of this driver (verify: record the result of the verification task from 8.1 or of the manual check procedure)

## 9. Integration tests (spec: build-distribution / jdbc-* in general)

- [x] 9.1 In `src/test/kotlin/dev/valksor/d1jdbc/integration/`, create the test infrastructure that reads connection information from environment variables and applies `enabledIf` on the presence of `CLOUDFLARE_API_TOKEN` (generation of a unique `it_` prefix and `DROP TABLE IF EXISTS` in `afterSpec`) (design D11. Verify: running without the environment variables skips them and `./gradlew test` is green)
- [x] 9.2 Write the vertical slice integration test: connect → `SELECT 1` → `CREATE TABLE it_xxx` → `INSERT` (integer, real, string, NULL, Japanese string) → verify values and types with `SELECT` → `DROP TABLE` (verify: `./gradlew test` green with the environment variables present)
- [x] 9.3 Write integration tests for failure cases against a real D1: `isValid()` = false and `28000` with an invalid token, `42000` for a `SELECT` on a nonexistent table (verify: same as above. Do not put the token value in logs or messages)

## 10. Completion gate (PLAN.md §3 change B)

- [x] 10.1 `./gradlew test` fully green without environment variables (integration tests are skipped, and `./gradlew check` including `verifyRuntimeDependencies` is green, with no added runtime dependencies)
- [x] 10.2 `./gradlew test` fully green with environment variables = **a SELECT against a real D1 succeeds** (completion gate). Confirm that no test tables remain
- [x] 10.3 `./gradlew shadowJar` green (including relocation verification + service file verification)
- [x] 10.4 Confirm that `openspec validate add-jdbc-core --strict` passes, and commit the whole set of changes unsigned (do not push)

> Names and external references were updated after this change was archived.
