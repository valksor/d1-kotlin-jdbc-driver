# Change C: Completion - Tasks

## 1. Common foundation (local-row ResultSet, classifier extension, quoting)

- [x] 1.1 Write tests that build a `D1ResultSet` from local row data (column layout, cursor, type conversion, and close match the behavior of the main spec) → implement the factory and make them green (`./gradlew test`)
- [x] 1.2 Write unit tests + PBT for PRAGMA detection and DDL (CREATE / ALTER / DROP) detection in the SQL classifier → extend the classifier and make them green
- [x] 1.3 Write PBT for the identifier quoting function for PRAGMA (no structural breakage for any string, doubling of `"`) → implement and make it green
- [x] 1.4 Write unit tests for the internal table exclusion filter (`_cf_*` / `sqlite_*`) → implement and make them green

## 2. Connection-related deltas (warnings, prepareStatement entry point)

- [x] 2.1 Write tests for `getWarnings` = null and no-op `clearWarnings` on Connection / Statement / ResultSet, and for Connection.getWarnings throwing after close, then make the implementation (specifying the change B fix, adding the after-close behavior) green
- [x] 2.2 Write tests that `prepareStatement` (including the overloads that specify generated keys) returns a prepared statement and throws on a closed connection → implement only the entry point (the body is in §3)

## 3. PreparedStatement

- [x] 3.1 Write MockWebServer tests: bind values are sent as params in the request body, values are not embedded into SQL, NULL binding, exception for out-of-range numbers, rejection of execution with unset parameters (0 requests)
- [x] 3.2 Write tests for parameter retention (reused on re-execution), `clearParameters`, overwriting on re-binding, and rejection of execution APIs that take SQL arguments
- [x] 3.3 Implement `D1PreparedStatement` and make 3.1-3.2 green
- [x] 3.4 Write tests for PreparedStatement batches: 1 request per item, recorded order, `int[]` mapping, `BatchUpdateException` with successful updateCounts on a mid-way failure, empty batch sends nothing → implement and make them green

## 4. Statement batches, generated keys, PRAGMA interception

- [x] 4.1 Write tests for Statement batches: 1 request joined with `;`, `result[]` → `int[]` mapping, `BatchUpdateException` on failure (no fabricated updateCounts), `clearBatch`, empty batch sends nothing → implement and make them green
- [x] 4.2 Write tests for generated keys: with `RETURN_GENERATED_KEYS`, `meta.last_row_id` is returned as 1 row; without it, and without `last_row_id`, an empty result set; null is never returned → implement and make them green
- [x] 4.3 Write tests for PRAGMA interception: a PRAGMA in the static response table returns 1 row with 0 requests, a PRAGMA not in the table (`table_info`, etc.) is sent to D1 → implement the static response table (minimal configuration at first) and the interception, and make them green

## 5. DatabaseMetaData

- [x] 5.1 Write self-reporting tests: the prescribed string of `getDriverName()`, driver version from the same source as `Driver.getMajorVersion()`, DBMS name `Cloudflare D1`, DBMS version from `SELECT sqlite_version()` cached per connection (`unknown` on failure) → implement and make them green
- [x] 5.2 Write PBT + unit tests for the conversion of JDBC patterns (`%` / `_`) → regular expressions → implement and make them green
- [x] 5.3 Write tests for `getTables` (script derived from sqlite_master, name order, type filter, pattern, internal table exclusion) → implement and make them green
- [x] 5.4 Write tests for `getColumns` / `getPrimaryKeys` (`PRAGMA table_info` script, definition order, nullability, affinity → JDBC type code mapping, KEY_SEQ of composite primary keys) → implement together with PBT for affinity detection and make them green
- [x] 5.5 Write tests for `getImportedKeys` / `getCrossReference` (`PRAGMA foreign_key_list` script, empty with no foreign keys, filtering by parent/child pair, through identifier quoting) → implement and make them green
- [x] 5.6 Write cache tests: enumerating the same table twice makes 1 PRAGMA request, and it is re-fetched after DDL on the same connection → implement and make them green
- [x] 5.7 Write tests that unsupported enumerations (`getProcedures`, etc., those DataGrip may call) return empty result sets with the column layout prescribed by JDBC → implement and make them green
- [x] 5.8 Write tests that `Connection.getMetaData()` returns `D1DatabaseMetaData` and throws after close → wire it up and make them green

## 6. Integration tests (run in an environment with CLOUDFLARE_API_TOKEN)

- [x] 6.1 Write an integration test that verifies SELECT on `sqlite_master` passes on a real D1 (if not possible, switch to the alternative path per design Open Question 2 before proceeding)
- [x] 6.2 Metadata integration tests: create `it_` tables (with foreign keys) and verify that getTables / getColumns / getPrimaryKeys / getImportedKeys return as expected on a real D1 and that `_cf_*` does not appear
- [x] 6.3 PreparedStatement + generated keys integration test: INSERT with binding → `getGeneratedKeys()` → read back with SELECT
- [x] 6.4 Batch integration tests: verify on a real D1 the atomicity of Statement batches (earlier statements do not remain after a mid-way failure) and the non-atomicity of PreparedStatement batches (successful ones remain)
- [x] 6.5 Run all of `./gradlew test` in an environment with a token and confirm it is green

## 7. CI

- [x] 7.1 Create `.github/workflows/ci.yml`: JDK 21 (Temurin) + setup-gradle, `./gradlew test` → `./gradlew shadowJar` + relocation verification. Confirm there are no secret references
- [x] 7.2 Run the same command sequence as CI locally in an environment equivalent to having no token, and confirm that integration tests are skipped and the result is green (`env -u CLOUDFLARE_API_TOKEN ./gradlew test`, etc.)
- [x] 7.3 Ask the user to push, and confirm that the first GitHub Actions run is green (first half of the completion gate)

## 8. Seed script and README

- [x] 8.1 Create `seed.sql`: idempotent (starting from `DROP TABLE IF EXISTS`), multiple tables with foreign keys, various type affinities, Japanese strings. The user reviews the content
- [x] 8.2 Implement the Gradle task `seedD1` (executes seed.sql through this driver, skips explicitly when there is no token), load it into the real D1, and check
- [x] 8.3 Write the README: supported scope (JetBrains IDE Database Tools only), DataGrip setup procedure, note on batch atomicity, MIT license, acknowledgment of the reference implementations (stating the policy of not copying code)

## 9. Completion gate

- [x] 9.1 Run `./gradlew shadowJar` + relocation verification, so that the distribution JAR can be referenced from the host
- [x] 9.2 Ask the user for visual verification in DataGrip: schema tree (tables, columns, foreign keys, `_cf_*` hidden), grid display and editing of the seed data. If introspection fails with `0A000` etc., identify the missing methods / PRAGMAs from the log, fix them, and ask again
- [x] 9.3 Add to PLAN.md §7 the observation from visual verification of "whether grid Submit uses executeBatch()" (design Open Question 3) and the final list of the static PRAGMA response table
- [x] 9.4 Confirm the completion gate is satisfied (CI green + visual verification in DataGrip), and summarize the results in preparation for archiving

## 10. Changing the DBMS self-report to SQLite (makes grid editing work, approved after experiment)

- [x] 10.1 Measure on D1 the availability of SQLite features (RETURNING / STRICT / RIGHT JOIN, etc.) and settle a fixed version value that does not contradict it
- [x] 10.2 Update the self-reporting requirement of the `jdbc-database-metadata` delta (DBMS name = SQLite, fixed version, stating the rationale) → `openspec validate --strict` green
- [x] 10.3 Implement and update tests: `DATABASE_PRODUCT_NAME` = SQLite, fixed version. Update the self-reporting assertions in unit and integration tests so that all are green
- [x] 10.4 Change the version scheme to 0.0.x (0.0.3 this time. The user makes the release decision, at which point it becomes 0.1.0). The change in JAR name prevents mistaken use of old builds
- [x] 10.5 Return the README to the plain custom driver procedure (remove the duplication approach, authenticate with the User/Password fields), and add an explanation of why it identifies as SQLite
- [x] 10.6 Record the experiment results, the adoption decision, and the version policy in design.md / PLAN.md, delete the experimental JAR, and build 0.0.3

