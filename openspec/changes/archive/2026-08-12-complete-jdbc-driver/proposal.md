# complete-jdbc-driver — Proposal

## Why

Change B completed one vertical JDBC slice (Driver / Connection / Statement / ResultSet, SELECT
against a real D1, DataGrip Test Connection green), but it does not yet reach what DataGrip is
actually for: no schema tree appears (`getMetaData()` is `0A000`), parameterized queries, batches,
and generated keys are unimplemented, and there is no CI or usage documentation. As change C of
PLAN.md §3, complete the driver and satisfy the completion gate "CI green + the user's visual
verification in DataGrip".

## What Changes

- **Implementation of the DatabaseMetaData family**: extend `DatabaseMetaData` /
  `ResultSetMetaData` far enough for DataGrip's introspection to pass. Enumeration of tables,
  columns, primary keys, and foreign keys (based on `PRAGMA table_info` /
  `PRAGMA foreign_key_list`, points 3-6 of PLAN.md §5), exclusion of internal tables
  (`_cf_*` / `sqlite_*`), self-reporting of the supported scope through `getDriverName()`
- **PreparedStatement**: parameter binding (D1 API params), support for executeQuery /
  executeUpdate / generated keys and batches
- **Batch execution and generated keys**: `Statement.executeBatch()` sends multiple statements in 1
  request (atomic, premised on the measurement results in PLAN.md §7), while `PreparedStatement`
  batches are split into requests (non-atomic). `meta.last_row_id` → `getGeneratedKeys()`
- **PRAGMA interception**: return static responses to PRAGMAs that D1 does not support, so that IDE
  introspection passes (point 2 of PLAN.md §5)
- **Specifying the warnings chain**: state "warnings are always empty (null)" as a requirement
  (carried over from change B. The implementation was fixed in change B; the spec did not record it)
- **CI**: run only unit tests + PBT on GitHub Actions (no token needed, PLAN.md §2)
- **README**: state the supported scope (JetBrains IDE Database Tools only), DataGrip setup
  procedure, and a seed script for visual verification in DataGrip

## Capabilities

### New Capabilities

- `jdbc-database-metadata`: external behavior of `DatabaseMetaData` - driver name and version,
  enumeration of tables / columns / primary keys / foreign keys, exclusion of internal tables,
  identifier quoting, caching of `table_info` results and clearing on DDL
- `jdbc-prepared-statement`: external behavior of `PreparedStatement` - parameter binding rules
  (type conversion, NULL, unset parameters), execution APIs, batches (split into requests,
  non-atomic)

### Modified Capabilities

- `jdbc-statement-resultset`: adds requirements for `Statement.executeBatch()` (multiple statements
  in 1 request, atomic, mapping to `int[]`), `getGeneratedKeys()`, and intercepted responses for
  PRAGMAs that D1 does not support
- `jdbc-driver-connection`: adds a requirement that the warnings chain is always empty (carried over
  from change B). Adds a requirement that `Connection.getMetaData()` returns a functioning
  `DatabaseMetaData` (currently `0A000`, so DataGrip shows "DBMS: UNKNOWN")

## Impact

- **Code**: new `D1DatabaseMetaData.kt` / `D1PreparedStatement.kt`, extensions to
  `D1Connection` / `D1Statement` / `D1ResultSet`. No new runtime dependencies (kotlin-stdlib only)
- **CI / repository**: new `.github/workflows/` (unit tests only, no secrets), README rewrite, seed
  script (`seed.sql` or a seeding Gradle task)
- **Tests**: more MockWebServer scripts (PRAGMA interception, batches, generated keys, internal
  table exclusion), more integration tests (`getImportedKeys()`, etc.), more PBT around SQL
  classification and quoting
- **Completion gate**: CI green + the user's visual verification in DataGrip (schema tree, foreign
  key display, `_cf_*` hidden, grid editing). The connection check was done in change B and does not
  need repeating (PLAN.md §7)

## Non-goals

- The D1 Sessions API and JDBC URL query parameters such as retries / timeouts
  (PLAN.md §4-4: not implemented this time)
- Support for explicit transactions (`setAutoCommit(false)` / commit / rollback)
  (the D1 HTTP API has no interactive transactions)
- Guaranteeing operation in JDBC hosts other than JetBrains IDEs (application embedding, etc.)
- Running integration tests in CI (no token is placed in CI. PLAN.md §2)
- URL and behavior compatibility with the reference implementations (PLAN.md §4-7)
