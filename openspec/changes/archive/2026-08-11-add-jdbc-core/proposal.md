# Change B: One vertical JDBC slice (Driver / Connection / Statement / ResultSet)

## Why

Change A completed the `internal/` layer (Json / D1HttpClient / SqlClassifier), but not a single
`java.sql.*` type is exposed yet, so it does not work as a "JDBC driver".
This change builds **one vertical slice** through Driver → Connection → Statement → ResultSet, so
that a `SELECT` against a real D1 succeeds through the JDBC API (completion gate of change B in
PLAN.md §3).
It also **transcribes the JDBC URL specification (PLAN.md §4), the entry point to every later
feature, into design.md so that it can be reviewed**. Once published, a URL specification imposes
backward compatibility, so it is reviewed at this point, before the implementation spreads.

## What Changes

- **Accepting JDBC URLs and resolving connection information**
  - Parsing and validation of `jdbc:cloudflare:d1://<database_id>` (PLAN.md §4-1/§4-2/§4-6).
    For URLs meant for another driver, `acceptsURL()` = false / `connect()` = null; for URLs meant
    for this driver but invalid, SQLException
  - user field = account_id / password field = API token. The equivalent path through Properties
    keys (`accountId` / `apiToken`) and the precedence are settled in design.md (PLAN.md §4-3)
  - `baseUrl` can be injected through Properties only (not through the URL query. PLAN.md §4-5)
  - Unknown Properties keys and URL query parameters are errors (to prevent typos from being
    silently ignored)
  - The UUID format of database_id is validated at connection time
- **Driver registration through ServiceLoader** (`META-INF/services/java.sql.Driver`).
  No `DriverManager.registerDriver` hack in static initialization (PLAN.md §5)
- **Minimal Connection implementation**: `createStatement()` / `close()` / `isClosed()` /
  `isValid()` (actually sends `SELECT 1`. PLAN.md §4-6) / queries such as read-only and auto-commit.
  The handling of transaction control is decided in design.md and reviewed
- **Minimal Statement / ResultSet implementation**: `executeQuery()` / `executeUpdate()` /
  `execute()`, a forward-only cursor, access by both column name and column index, mapping from D1
  JSON values to JDBC types (`getString` / `getInt` / `getLong` / `getDouble` / `getBoolean` /
  `getObject`, etc.), and `wasNull()`. `ResultSetMetaData` is only a minimal implementation that
  returns column names and column count
- **Delegation of unimplemented methods**: provide default implementations in which every JDBC
  method returns `SQLFeatureNotSupportedException`, and override only the supported methods using
  `by` delegation (PLAN.md §5)
- **Conversion from the D1ClientException family to the SQLException family** (which design D5 of
  change A assigned to change B). Follows the mapping table in PLAN.md §4-6 (invalid format = 08001 /
  authentication failure = 28000 / SQL syntax error = 42000 / retry exhaustion = 08006 /
  unimplemented = 0A000)
- Introduction of **integration tests**: a Kotest `enabledIf` gate on the presence of
  `CLOUDFLARE_API_TOKEN`, the real DB `d1-jdbc-driver-test`, and tables with the `it_` prefix with
  teardown (PLAN.md §6-3)
- Enumerated in design.md (not implemented): candidate future query parameters (PLAN.md §4-4), and
  an explicit statement of URL incompatibility with the reference implementations (PLAN.md §4-7)

### Non-goals (out of scope)

- The `DatabaseMetaData` family (`getTables` / `getColumns` / `getImportedKeys` / `getDriverName`, etc.) → change C
- `PreparedStatement` / batch execution / `getGeneratedKeys()` → change C
- PRAGMA interception, exclusion of internal tables (`_cf_*` / `sqlite_*`), `PRAGMA table_info` cache → change C
- CI (GitHub Actions), README, visual verification in DataGrip → change C
- The D1 `/raw` endpoint, the Sessions API, implementation of URL query parameters (PLAN.md §4-4 is only enumerated)
- Scrollable or updatable ResultSets, fetch size control, and timeout settings on `Statement`

## Capabilities

### New Capabilities

- `jdbc-driver-connection`: accepting, parsing, and validating JDBC URLs, resolution rules for
  credentials and `baseUrl`, driver registration through ServiceLoader, the Connection lifecycle and
  the behavior of `isValid()`
- `jdbc-statement-resultset`: the execution API of `Statement` (query / update / generic) and the
  `ResultSet` cursor, column access, type mapping, and `wasNull()`, plus minimal behavior of
  `ResultSetMetaData`
- `jdbc-error-mapping`: rules for converting the `D1ClientException` family and the `errors[]` of
  the D1 API into `SQLException` subclasses + SQLState, `SQLFeatureNotSupportedException` for
  unimplemented methods, and messages that contain no secrets

### Modified Capabilities

- `build-distribution`: the distribution JAR contains `META-INF/services/java.sql.Driver` and it is
  not lost after shadowJar (new requirement). Also updates the requirement "Test execution without
  network" to match the premise that integration tests now exist (gated automatically on the
  presence of environment variables)

## Impact

- New files: `D1Driver.kt` / `D1Connection.kt` / `D1Statement.kt` / `D1ResultSet.kt` /
  `D1ResultSetMetaData.kt` under `src/main/kotlin/dev/valksor/d1jdbc/`; the URL parser, the
  foundation for delegating unimplemented methods, and exception conversion in `internal/`;
  `src/main/resources/META-INF/services/java.sql.Driver`
- New tests: example tests for Driver/Connection/Statement/ResultSet with MockWebServer, PBT for URL
  parsing, and integration tests in `src/test/.../integration/` (enabledIf gate)
- Impact on existing code: the `internal/` layer API is used as is in principle. Only minimal
  additions are made when information the JDBC layer needs is missing (no changes that break the
  change A specs)
- Dependencies: none added (kotlin-stdlib remains the only runtime dependency. `java.sql` ships with
  the JDK)
- Secrets: the integration tests read `CLOUDFLARE_ACCOUNT_ID` / `CLOUDFLARE_API_TOKEN` /
  `CLOUDFLARE_D1_DATABASE_ID`. Their values do not appear in code, logs, or assertion messages

> Names and external references were updated after this change was archived.
