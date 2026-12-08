# Change C: Completion - Design

## Context

Through change B, one vertical slice of Driver / Connection / Statement / ResultSet works in
`dev.valksor.d1jdbc`, and DataGrip's Test Connection is green (see proposal.md for the motivation;
the four delta specs are the source of truth for requirements). Unimplemented methods fall to
`SQLFeatureNotSupportedException` (`0A000`) through `by` delegation, so the main work of this change
is "overriding and filling in the methods that are needed". DataGrip's introspection hits `0A000` in
the order `getMetaData()` → enumeration of tables, columns, and keys, so filling these in leads
directly to the completion gate (schema tree display).

The batch design is premised on the measurement results in PLAN.md §7 (multiple statements in 1
request are atomic / parameters + multiple statements are rejected with code 7400).

## Goals / Non-Goals

**Goals:**

- DataGrip's introspection completes without hitting `0A000`, and the schema tree
  (tables, columns, primary keys, foreign keys, `_cf_*` hidden) is displayed
- Consolidate metadata enumeration, static PRAGMA responses, and empty result sets into one
  mechanism, "building a ResultSet from local row data", which involves no HTTP
- Keep the semantic difference between Statement batches (atomic) and PreparedStatement batches
  (non-atomic) consistent in three places: spec, tests, and README
- Set up CI (unit tests only) and the README, so that only the user's visual verification is needed
  for the release decision

**Non-Goals:**

- Complete reporting of column SQL types and precision (refinement of
  `ResultSetMetaData.getColumnType` goes only as far as an affinity-based approximation)
- Individual verification on JetBrains products other than DataGrip (trust the shared Database Tools
  implementation)
- Performance optimization (metadata prefetching, parallel retrieval, etc.)

## Decisions

### 1. Metadata retrieval path: sqlite_master + PRAGMA

- Table and view enumeration (`getTables`) is obtained by issuing
  `SELECT name, type FROM sqlite_master WHERE type IN ('table','view')` to D1.
  Internal tables (`_cf_*` / `sqlite_*`) are excluded by a **client-side filter**, not by the SQL
  WHERE clause (so that the exclusion rule lives in one function that unit tests and PBT cover)
- Columns (`getColumns`) and primary keys (`getPrimaryKeys`) are built from
  `PRAGMA table_info(<quoted>)`, and foreign keys (`getImportedKeys` / `getCrossReference`) from
  `PRAGMA foreign_key_list(<quoted>)` (point 4 of PLAN.md §5)
- Identifiers passed to PRAGMA always go through the in-house quoting function (doubles `"` to `""`
  and wraps in `"..."`) (point 6 of PLAN.md §5). This function is a PBT target (round trip for any
  string, no structural breakage)
- JDBC pattern arguments (`%` / `_`) are not passed to SQLite `LIKE`; they are converted to regular
  expressions and matched on the client side (the driver controls the escaping rules and avoids
  extra round trips to D1)

**Alternative**: doing all enumeration with a single SQL statement (a JOIN on `sqlite_master`) is
rejected because it is uncertain whether D1 supports PRAGMAs in function form
(`pragma_table_info`). Issuing PRAGMA directly is a path also proven in the reference
implementations (consulted as a behavior specification. The code is not looked at).

### 1-2. Namespace: report a single schema `main` [found on a real DataGrip, 2026-08-12]

Initially, the driver reported having neither catalogs nor schemas (empty enumeration,
`supportsSchemasIn*` = false), but visual verification in DataGrip showed that **the schema tree is
empty even though Test Connection is green**. DataGrip's generic introspector creates
catalog/schema nodes first and then hangs tables under them, so with no namespace at all, there is no
place for tables, and `getTables` is never reached.

Fix: report a single schema **`main`**, matching the name of SQLite's main database
(D1 itself also answers schema=main to `PRAGMA table_list`).

- `getSchemas()` returns just the one row `main`. Catalog enumeration stays empty
- `TABLE_SCHEM` / `PKTABLE_SCHEM` / `FKTABLE_SCHEM` in the rows returned by table, column, and key
  enumeration are also `main` (if left null, they are not attached to the schema node)
- `supportsSchemasInTableDefinitions` / `InDataManipulation` / `InIndexDefinitions` are set to true
  (SQLite accepts the `main.t` qualification. With false, the IDE skips schema enumeration)
- `Connection.getSchema()` also returns `main` to keep the reporting consistent
- Matching of schema arguments is lenient: null and the empty string count as a match (under strict
  JDBC interpretation the empty string means "no schema", but being too strict leads straight to the
  accident of the tree going empty again)

### 2. Local-row ResultSet: common foundation for metadata and static responses

Make it possible to build the row source of `D1ResultSet` both from "a D1 response" and from "a
locally built list of rows" (add an internal constructor or factory). This is shared by three uses:

- result sets for metadata enumeration (the column layout prescribed by JDBC)
- static responses to PRAGMAs that D1 does not support
- empty result sets (`getProcedures`, etc., and when no generated key was obtained)

The advantage is that type conversion, cursor, and close behavior all stay as the existing
requirements of the main spec (jdbc-statement-resultset).

### 3. PRAGMA interception: static response table + pass-through list

Add PRAGMA detection to the SQL classifier (change A) and intercept at Statement execution:

- **Static response table**: for PRAGMAs that D1 does not accept but the IDE issues, such as
  `journal_mode` → `wal`, return "one row that is plausible for SQLite". The table is consolidated
  in one constant map
- **Pass-through**: PRAGMAs not in the table (`table_info` / `foreign_key_list`, etc.) go to D1 as is
- The initial table is built with a minimal configuration, referring to the **behavior
  specification** of the reference implementations (which PRAGMAs they handle), and is extended if
  visual verification in DataGrip reveals gaps (Open Question 1)

**Settled by measurement (2026-08-12, real D1)**: which PRAGMAs D1 accepts was actually measured,
and the table was narrowed to "only what D1 rejects". D1 rejects unsupported PRAGMAs with
`SQLITE_AUTH` (vendor code 7500).

| Accepted by D1 (not intercepted) | Rejected by D1 (in the static response table) |
| --- | --- |
| `foreign_keys` / `page_size` / `recursive_triggers` / `table_info` / `foreign_key_list` / `index_list` / `table_list` | `journal_mode` / `encoding` / `locking_mode` / `auto_vacuum` / `synchronous` / `temp_store` / `busy_timeout` / `cache_size` / `user_version` / `schema_version` / `application_id` / `max_page_count` |

Intercepting what D1 can answer would disagree with the actual settings, so accepted PRAGMAs were
removed from the table.

A PRAGMA that sets a value (`PRAGMA foreign_keys = ON`, etc.) and matches the static response table
is also swallowed as a success (so as not to stop the IDE's connection initialization).

### 4. Batch execution: Statement uses 1 request, PreparedStatement splits

| | Statement | PreparedStatement |
| --- | --- | --- |
| Sending | Recorded SQL joined with `;` into 1 request | 1 request per parameter set |
| Atomicity | **Atomic** (D1's implicit transaction) | **Non-atomic** |
| On success | Each `meta.changes` in `result[]` → `int[]` | `meta.changes` of each response → `int[]` |
| On failure | All statements rolled back. `BatchUpdateException` (updateCounts empty = no statement is committed) | Stops at the failed item. `BatchUpdateException` (keeps updateCounts of successful items) |

- D1 does not return the index of the failed statement, so on a Statement batch failure
  updateCounts are not fabricated (as in the delta spec)
- When joining with `;`, a `;` inside a string literal in the recorded SQL is not a problem
  (the SQL is only joined, not split. D1 does the splitting)
- Combining `Statement.RETURN_GENERATED_KEYS` with batches is not considered (undefined in JDBC too)

**Alternative**: PreparedStatement batches could also be made atomic by embedding values into SQL
and sending 1 request, but this is rejected because it violates "do not embed bind values into SQL"
(a MUST NOT in the jdbc-prepared-statement delta, to prevent injection). The README also states that
they are non-atomic.

### 4-2. Accepting setAutoCommit(false) [found on a real DataGrip, 2026-08-12]

Change B had decided that "disabling auto-commit is rejected (so as not to suggest that rollback can
undo)" (change B design.md D5, approved in review), but visual verification in DataGrip showed that
**grid editing Submit does not work**, so it was changed to accept (approved by the user).

DataGrip behavior found by measurement:

- Grid Submit unconditionally uses the call sequence `setAutoCommit(false)` → DML → `commit()`,
  **even when** the toolbar Tx mode is **Auto** and the change is **1 cell**
- The `DatabaseMetaData.supportsTransactions()` = false report is not consulted
- No IDE setting avoids this (the Tx dropdown / Transaction control in the data source Options /
  Submit changes immediately in Settings - none changes the call sequence. The official JetBrains
  documentation does not describe this JDBC-level behavior either)

The line after the change - cut according to "whether it would be a lie":

| Call | Behavior | Reason |
| --- | --- | --- |
| `setAutoCommit(false)` | Accepted (only remembers the state) | Rejecting makes grid editing unusable |
| Execution | As before, each statement is committed when sent | D1 has no interactive transactions |
| `commit()` (while disabled) | Succeeds as a no-op | "Everything is already committed" is literally true, not a lie |
| `rollback()` | **Always throws** (the message says the effects remain) | Succeeding would be the lie "it was undone". This is the one line kept from change B |

**Alternative**: making rollback also succeed as a no-op would remove the IDE errors completely, but
it is rejected because on a failed Submit it would mislead both the host and the user into thinking
"the changes were undone" (the very reason change B chose to reject).

**Addendum (same day)**: accepting setAutoCommit(false) alone still left Submit failing
(the rollback exception is displayed last and hides the original failure). Measurement confirmed
that the DML itself (including `main.` qualification and prepared statements) passes D1, so the
cause was judged to be remaining 0A000 in auxiliary calls on the Submit path, and acceptance was
widened as far as it is not a lie:

- `setTransactionIsolation(standard level)` → accepted as a no-op (the IDE sets it when starting a
  transaction. D1 executes each request atomically and serially, so the actual behavior is never
  weaker than any requested level. Queries keep returning the real TRANSACTION_NONE)
- `PreparedStatement.getParameterMetaData()` → answers the count (number of placeholders)
  accurately, and the types with the JDBC values that mean "unknown"
- `setSavepoint()` is left as is (cannot be supported in principle. Whether the IDE respects
  `supportsSavepoints()` = false is observed in visual verification)

As a lesson, the principle for methods the IDE may call on the grid Submit path (transaction
control, parameter preparation) is "do not throw; answer with values that are not lies".

**Addendum 2 (same day, confirmed by stack trace)**: Submit still failed after the above. The Submit
stack trace contained only the rollback exception (no other failure), and the DML had not reached
D1. In other words, **right after starting a transaction (before sending DML), DataGrip
unconditionally calls a defensive rollback to clean up the session**. Always throwing from rollback
was what killed Submit.

Fix: the condition for rejecting rollback was refined to "only when it would be a lie". The
connection records whether a statement that may write (other than reads and PRAGMAs) was executed
while auto-commit was disabled:

- No record → rollback succeeds as a no-op ("nothing is undone" is literally true)
- Record present → throws as before (because the effects could not be undone). The record is reset
  when the section is closed by commit or setAutoCommit

As a side effect, when a single-statement Submit fails at the DML stage, that statement has no
effect either, so rollback succeeds and the user sees the original DML error as is (preventing
situations like this one, where the rollback exception hides the real cause).

**Addendum 3 (same day)**: after getting through the transaction path, the DML that DataGrip
generated was itself rejected by D1. When used with an unknown DBMS (Generic dialect), DataGrip
generates an UPDATE with a table alias without `AS`
(`UPDATE main.<table> t SET t.<col> = ...`), but SQLite's UPDATE syntax requires `AS` for aliases,
so this is a syntax error. The driver does not rewrite SQL generated by the host (policy).
Also observed: a Submit of a single-cell change is sent with `PreparedStatement.executeUpdate()`
(not `executeBatch()`. A partial answer to Open Question 3. Behavior for multi-row changes continues
to be observed in visual verification).

**Addendum 4 (same day)**: the initially proposed fix, "select SQLite as the Dialect on the Options
tab of the driver settings", **was found not to work on a real installation**. The Dialect setting
only affects editor completion and highlighting; DML generation in the data editor is determined by
"which DBMS type DataGrip treats the driver as" (a custom driver is always unknown = generic
generation. There is an identical case on the JetBrains support forum: Mimer SQL with basic support
has the same aliased UPDATE rejected). The correct fix was **to duplicate the SQLite driver bundled
with DataGrip and replace its Driver Files with this driver's JAR**. A duplicated driver inherits
DBMS type SQLITE, so both DML generation and introspection are for SQLite. The README procedure was
rewritten.

Note that the README of a reference implementation also describes the Dialect setting as "needed for
autocompletion" (not for DML generation), and the original isaac-mcfadyen version stated in its
Known issues that "direct editing from the table UI is not supported (editing with SQL is
possible)". In other words, grid editing not working with a Dialect-specified setup was a known
limitation even then, not a behavior change from a DataGrip upgrade. Making grid editing work is an
area the reference implementations did not solve.

Related: the unmerged PR #7 (2.0 branch) of the isaac-mcfadyen version tries to make DataGrip
recognize the driver as SQLite by "impersonating SQLite at runtime", returning product name
"SQLite" and a fixed product version (the aim is the same as this change's duplication approach:
"make the DBMS type SQLITE"). However, the README of that branch still keeps the Known issue that
grid editing is not supported, and there is no claim or verification of improvement. This change
adopts the duplication approach, which keeps the self-reporting honest (DBMS name = Cloudflare D1).
It is recorded as the next experiment candidate if the duplication approach falls short (adopting it
requires review as a spec change).

**Addendum 5 (same day, final decision)**: the user verified an experimental build that changes only
the DBMS name to SQLite as a plain custom driver (with User/Password fields), and **both Test
Connection and grid editing Submit across multiple rows and columns succeeded**. This confirmed
that "DataGrip decides the DML dialect from `getDatabaseProductName()` at runtime", so the following
were officially adopted:

- `getDatabaseProductName()` = `SQLite` (for the IDE's dialect detection. Reporting that "it is
  really D1" is the job of `getDriverName()` and the README)
- `getDatabaseProductVersion()` = the measurement-based fixed value `3.45.1` (the availability of
  SQLite features on D1 was measured: up to `jsonb` of 3.45 is available, `if()` of 3.48 is not.
  The IDE uses the version to decide whether version-dependent features can be used, so it is not
  overstated)
- **The SQLite driver duplication approach is abolished** (removed from the README). Authentication
  is back to the normal User/Password fields, and the two problems that came with duplication
  (plaintext token storage on the Advanced tab, and the clash between the Xerial properties that
  DataGrip injects and the strict rejection of unknown keys) no longer occur, so the proposal to
  change the unknown key rejection spec is **withdrawn**
- The static PRAGMA responses extended for the duplication approach (`database_list`, etc.) are
  **kept**, because introspection under SQLite detection may also call them
- Version policy: until release, increase monotonically within 0.0.x for each verification build
  (0.0.3 this time). **Raise to 0.1.0 only when the user makes the release decision** (PLAN.md §1)

Along with this, the queries issued by the SQLite introspector were measured against a real D1, and
the static response table was extended (responses generalized to multiple columns and rows):

- Accepted by D1: `table_xinfo` / `index_info` / `index_xinfo` / the `sql` column of
  `sqlite_master` (original DDL text) / `rowid` references
- Rejected by D1 → added to the static responses: `database_list` (the single `main` entry) /
  `collation_list` (BINARY, NOCASE, RTRIM) / `function_list` (empty) / `module_list` (empty) /
  `freelist_count` (0)

### 5. Generated keys: snapshot at execution time

When an update execution completes, `meta.last_row_id` is recorded on the statement, and
`getGeneratedKeys()` builds a **local-row ResultSet** from the recorded value (not a column named
`last_insert_rowid()` but a single simple column equivalent to `GENERATED_KEY`) and returns it. For
executions where `RETURN_GENERATED_KEYS` was not specified, nothing is recorded and an empty result
is returned (as in the delta spec).

### 6. DBMS self-reporting

- `getDatabaseProductName()` = `Cloudflare D1` (static)
- `getDatabaseProductVersion()` = `unknown` (static).
  **The initial design issued `SELECT sqlite_version()` and cached it per connection, but
  measurement on a real D1 showed that D1 has no means at all of stating its version, so the query
  itself was dropped (2026-08-12)**. `sqlite_version()` and `sqlite_source_id()` are rejected with
  "not authorized to use function", and `PRAGMA compile_options` with `SQLITE_AUTH`.
  Sending a query that always fails on every connection only adds round trips and errors, so no
  network access happens here. An empty string is not returned, to keep the IDE display from falling
  to "unknown DBMS" instead of "unknown version" (as the delta spec requires).
  `getDatabaseMajorVersion()` / `getDatabaseMinorVersion()` return 0
- `getDriverName()` = `Cloudflare D1 JDBC Driver for JetBrains IDEs`,
  `getDriverVersion()` = the Gradle project version embedded through a resource
  (same source as `Driver.getMajorVersion()` to prevent disagreement)

### 7. table_info cache

- A per-connection `Map<table name, table_info result>`. `foreign_key_list` is handled the same way
- When the SQL classifier detects DDL (CREATE / ALTER / DROP), **clear the whole** cache of that
  connection (no per-table invalidation. DDL is infrequent, and clearing everything is enough)
- DDL from other connections cannot be detected (see Trade-offs)

### 8. CI: GitHub Actions, unit tests only

- `.github/workflows/ci.yml`: on push / PR, `./gradlew test` → `./gradlew shadowJar` +
  relocation verification task. JDK 21 (Temurin) + Gradle Wrapper
- No secrets are configured at all. Integration tests are skipped automatically by Kotest's
  `enabledIf` because `CLOUDFLARE_API_TOKEN` is absent (this "green even without a token" is itself
  a verification item of the gate)

### 9. Seed script and README

- Commit `seed.sql` at the repository root: 2-3 tables with foreign keys (`users` / `orders`, etc.)
  + various type affinities + Japanese strings. It starts with `DROP TABLE IF EXISTS` and is an
  idempotent script that yields the same state however many times it is run
- Loading is done by the Gradle task `seedD1` (connects using environment variables and executes
  `seed.sql` through this driver = dogfooding). Skips with an explicit message when there is no token
- README: supported scope (JetBrains IDE Database Tools only, other hosts not guaranteed), DataGrip
  setup procedure (a clean version of the procedure in PLAN.md §6), a note on batch atomicity,
  MIT license, acknowledgment of the reference implementations (including the policy of not copying
  code)

## Risks / Trade-offs

- [DataGrip calls an unexpected metadata method and fails with `0A000`] → the policy of returning
  empty result sets for enumeration (delta spec) absorbs most cases. Find the rest in visual
  verification and add static responses if needed
- [D1 may reject SELECT on `sqlite_master`] → put a task that verifies this first in the integration
  tests. If rejected, switch to a `PRAGMA`-based alternative (Open Question 2); the spec only defines
  enumeration behavior, so the impact stays within the design
- [Gaps in the static PRAGMA response table] → the premise is to identify gaps from DataGrip's query
  log in the visual verification phase and add them. The structure makes an addition to the table 1
  line of code + 1 test
- [The cache goes stale due to DDL from other connections] → accepted. DataGrip introspects over 1
  connection and reconnects on Refresh, so the practical harm is small. Not written in the README
  (JDBC in general does not guarantee that others' metadata changes are reflected immediately either)
- [The user mistakes non-atomic PreparedStatement batches for atomic] → state it in three places:
  spec, README, and the `BatchUpdateException` message
- [Gradle dependency downloads in CI are unstable] → use the actions cache (setup-gradle). No
  retries (deal with instability case by case)

## Open Questions

1. The final exhaustive list of the static PRAGMA response table - the initial table was settled by
   measuring acceptance/rejection on a real D1 (table in Decision 3, 2026-08-12). Whether the IDE
   issues other PRAGMAs is observed in visual verification in DataGrip, and they are added if needed
   (the spec defines only the behavior "what is in the table gets a static response, what is not
   passes through", so the table contents can be updated within the tasks)
2. ~~Whether D1 allows SELECT on `sqlite_master`~~ - **resolved (2026-08-12)**: confirmed by
   integration tests to pass on a real D1. No alternative path is needed
3. Whether DataGrip's grid Submit uses `executeBatch()` - observe in visual verification and record
   the result in PLAN.md §7 (does not affect the change C implementation. Observation only)

## Satisfaction of the completion gate (2026-08-12)

Both parts of the change C completion gate in PLAN.md §3, "CI green + the user's visual verification
in DataGrip", were satisfied.

- **CI green**: the first run on GitHub Actions (valksor/d1-kotlin-jdbc-driver) succeeded.
  Without secrets, unit tests + PBT (more than 350) → shadowJar + relocation / service registration
  verification all passed. Integration tests were skipped automatically by enabledIf
- **Visual verification in DataGrip**: the user confirmed Test Connection (DBMS: SQLite 3.45.1 /
  Driver: Cloudflare D1 JDBC Driver for JetBrains IDEs 0.0.3), the schema tree (tables, views,
  columns, primary keys, foreign keys, self-referencing FK, `_cf_*` and `sqlite_*` hidden), grid
  display of the seed data, and grid editing Submit (single cell, multiple rows, multiple columns)
- Locally, the history was re-signed at push time (aligned to origin after confirming the trees match)

> Names and external references were updated after this change was archived.
