# Implementation Plan: Kotlin JDBC Driver for Cloudflare D1

This is the summary of what was settled in the planning session (2026-08-11). Implementation sessions start from this document.
Standing conventions move to `openspec/project.md`, and per-unit design moves to each change's proposal/design.md.

## 1. Project Goal and Basic Policy

Write a new Kotlin driver that translates the Cloudflare D1 HTTP API into the JDBC interface.
The primary target is use from DataGrip (JetBrains IDE). It is distributed as a single self-contained shaded JAR.

### Settled Decisions

| Item | Decision |
| --- | --- |
| License | MIT |
| Implementation language | Kotlin (JVM) |
| Build | Gradle Kotlin DSL + Wrapper |
| Runtime dependencies | kotlin-stdlib only (relocated and bundled in the shaded JAR) |
| HTTP | JDK standard `java.net.http.HttpClient` |
| JSON | In-house minimal JSON parser/writer (specialized for the D1 response structure) |
| jvmTarget | The newest version that DataGrip's JBR accepts. Check the JBR version during implementation and fix the value (probably 21). No compatibility work for older JVMs (such as 11) |
| kotlin-stdlib relocation | Yes (to `<own package>.shaded.kotlin`). Prevents stdlib conflicts with Kotlin-based hosts such as DataGrip |
| D1 for integration tests | Database name `d1-jdbc-driver-test` (already created in a Cloudflare account dedicated to integration tests) |
| Development process | Spec-driven with OpenSpec (Fission-AI/openspec) |
| Supported scope | Only use from the Database Tools of JetBrains IDEs (DataGrip, IntelliJ IDEA Ultimate, etc.) is supported. Behavior in other JDBC hosts, such as application embedding, is not guaranteed. Cloudflare Workers has no Java runtime, so it is not considered as a usage path (investigated 2026-08) |
| Naming policy | The repository and artifact name is `d1-kotlin-jdbc-driver` (renamed 2026-08-12; set in `rootProject.name` and used as the base of the JAR name). The supported scope is stated in the README and `getDriverName()`, not in the name. The local folder stays `/workspaces/d1-kotlin-jdbc` (to keep the devcontainer volumes and SSH settings) |
| Versioning | Until release, stay on the **0.0.x series** and increase it monotonically for each verification build (DataGrip may not pick up a replaced JAR with the same name, so change the number, and therefore the JAR name, every time to avoid using a stale build by mistake). **The user decides when the driver is releasable and raises it to 0.1.0 at that point** (decided 2026-08-12. The early 0.1/0.2 were pre-release working numbers and are treated as skipped) |

### Definition of "Zero Dependencies"

Runtime dependencies = kotlin-stdlib only. Test dependencies (Kotest / kotest-property / MockWebServer, etc.) and
build-time plugins (Shadow, etc.) are out of scope; choose them freely for efficiency.

### No-Copying Rule (Most Important, Unconditional)

Copying code from the reference implementations cloned into `reference/` (afkfish/d1-jdbc-driver, isaac-mcfadyen/d1-jdbc-driver)
is **completely forbidden, whatever the license**. This includes copying code, comments, and identifier names.
Only design ideas and behavioral specifications may be taken (see §7).
Make no exceptions such as "it is short" or "this is the MIT part". This rule is also stated in CLAUDE.md
(OpenSpec 1.8 does not generate or modify CLAUDE.md, so it is fine to create our own).

## 2. Development Environment

- Connect from Claude Desktop over SSH to a devcontainer on mac + Docker Desktop (reusing the existing
  `Host devcontainer-*` + ProxyCommand configuration). SSH host name: `devcontainer-d1-kotlin-jdbc`
- Remote folder: `/workspaces/d1-kotlin-jdbc`

### devcontainer.json Essentials

- Image: `mcr.microsoft.com/devcontainers/java:21`
- features: **add `ghcr.io/devcontainers/features/node:1`** in addition to `sshd` (the OpenSpec CLI
  requires Node.js 20.19+, and the base image has no Node)
- mounts:
  - SSH public key (read-only bind)
  - `~/.config/d1-jdbc/secrets.env` → `/tmp/d1-secrets.env` (read-only bind)
  - `claude-code-config-${devcontainerId}` → `~/.claude` (named volume)
  - `gradle-cache-${devcontainerId}` → `~/.gradle` (named volume)
- **Do not** move `build/` into a named volume (the host's DataGrip reads the shaded JAR from it)

### post-create.sh Essentials

- Install `netcat-openbsd` and register the public key in authorized_keys
- chown the named volumes
- Propagate `CLAUDE_CONFIG_DIR` and the `/tmp/d1-secrets.env` environment variables through `.bashrc`
- **Add `npm install -g @fission-ai/openspec@latest`**

### Allowed Domains If Egress Restriction Is Introduced

`services.gradle.org` / `plugins.gradle.org` / `repo1.maven.org` / `api.cloudflare.com` /
**`registry.npmjs.org`** (added for OpenSpec)

### Secret Management

- Put `CLOUDFLARE_ACCOUNT_ID` / `CLOUDFLARE_API_TOKEN` / `CLOUDFLARE_D1_DATABASE_ID` in
  `~/.config/d1-jdbc/secrets.env` (host side, chmod 600) and bind it read-only into the container.
  Do not use an in-repository `.env`
- This approach lowers the probability of accidental commits, copies, and leaks into context;
  it is not access control against processes inside the container

### API Token (Already Issued; Operating Rules)

- A free Cloudflare account dedicated to integration tests was created with the existing user's dashboard
  "Create Account" feature (available since 2026-08; up to 5 Free accounts per user)
- Use an **Account API Token (Account Owned Token)** (issued and managed in the dedicated account under
  Manage Account → Account API Tokens). Permissions: **D1 / Edit only** /
  keep the TTL short (2 to 4 weeks) and reissue when it expires
  - An Account API Token structurally cannot reach outside its account, so
    "forgetting to restrict Account Resources" cannot happen
  - An Account API Token cannot call `/user/*` endpoints, but the driver only uses the D1 API
    under `/accounts/`, so this has no effect (see §4-3)
- D1 permissions cannot be narrowed to a single database, so the blast radius is limited by account separation.
  A leak only loses the disposable test DB
- Verification (the endpoint for Account API Tokens; `/user/tokens/verify` answers Invalid API Token):
  `curl "https://api.cloudflare.com/client/v4/accounts/$CLOUDFLARE_ACCOUNT_ID/tokens/verify" -H "Authorization: Bearer $CLOUDFLARE_API_TOKEN"`
- If CI runs integration tests in the future, issue an Account API Token separate from the local one
  (for example `d1-jdbc-local` / `d1-jdbc-ci`: they can be revoked independently and the audit log distinguishes the path.
  Reconsider the CI TTL at introduction). In the current plan, CI runs unit tests only and needs no token

## 3. Development Process with OpenSpec

### Flow of the First Session

1. VS Code "Reopen in Container" → post-create.sh installs nc / Node / the OpenSpec CLI
2. **The user** runs `openspec init` once in the VS Code integrated terminal (done, v1.8.0).
   It generates `openspec/config.yaml` (specs/ and changes/ are empty), `.claude/commands/opsx/`, and
   `.claude/skills/openspec-*`. CLAUDE.md is not generated or modified. Commit these
3. Connect over SSH from Claude Desktop and start a session (open it after init, because `/opsx:*`
   is loaded at session start)
4. Write the conventions in this document into **`context:` (and `rules:` if needed) in `openspec/config.yaml`**,
   create CLAUDE.md (no-copying rule, etc.), then start implementation with `/opsx:propose` for change A

### What Is Committed

- OpenSpec output such as `openspec/` and `.claude/commands/`: **commit**
- `reference/` (clones of the reference implementations): **gitignore** (do not commit)

### Change Breakdown (Three Changes)

Long autonomous runs with Opus 5 take priority, so change boundaries are placed only where human judgment adds value.
Each change's tasks.md carries the fine-grained work checkpoints.

| change | Content | Completion gate |
| --- | --- | --- |
| **A. Foundation** | Gradle skeleton (Wrapper / shadowJar / relocation) + minimal JSON parser + D1HttpClient (including retries) | All unit tests + PBT green, relocation verification task passes (nothing directly under `kotlin/` remains in the JAR, etc.) |
| **B. End-to-end JDBC slice** | Driver / Connection / Statement / ResultSet + integration tests. **Fix the JDBC URL specification (§4) in proposal/design.md and get it reviewed** | A SELECT against real D1 works (integration tests green) |
| **C. Completion** | DatabaseMetaData + PreparedStatement / batch / generated keys + CI (GitHub Actions, unit tests only) + README (state the supported scope, DataGrip setup steps) | CI green + visual check in DataGrip by the user |

## 4. JDBC URL Specification (Settled; Copy into Change B's design.md)

1. **Subprotocol**: `jdbc:cloudflare:d1://...`. Product-name-based multi-segment colons
   (the same practice as `jdbc:oracle:thin:`). The author name does not appear in the URL; the package name expresses it
2. **Path**: database_id (UUID) only. The account_id is not part of the URL
3. **Credentials**: user field = account_id / password field = API token (matches DataGrip's Password
   protection). For programmatic use, provide an equivalent path through Properties keys (`accountId` / `apiToken`)
   and state the precedence in design.md. **Putting the token in the URL is forbidden**.
   Both token types (User API Token / Account API Token) are supported without distinction.
   Therefore the driver calls only the D1 API under `/accounts/` and never uses `/user/*` endpoints
   (such as `/user/tokens/verify`), because an Account API Token cannot call `/user/*`.
   Global API Key (the `X-Auth-Email`/`X-Auth-Key` scheme) is not supported
4. **Query parameters**: not implemented this time. design.md only lists future candidates
   (most are expected to be driver behavior settings rather than D1 API options:
   retries, timeouts, `/raw` selection, Sessions API support, etc.)
5. **baseUrl**: injectable through Properties only (default `https://api.cloudflare.com`).
   Specifying it in the URL query is not allowed because it would be an attack surface (a crafted URL could redirect
   where the token is sent). Exposure through MockWebServer tests and DataGrip's Advanced tab is just right
6. **Parsing rules and error specification**:
   - URL meant for another driver → `acceptsURL()` returns false / `connect()` returns null without throwing (the JDBC contract)
   - URL meant for this driver but invalid → throw an `SQLException` type. Validate the database_id UUID format at connect time
     (so that Test Connection fails immediately, as with the MySQL/PostgreSQL drivers)
   - Unknown query parameters and Properties keys are errors (so typos are not silently ignored)
   - `Connection.isValid()` is implemented by sending `SELECT 1`, so that "wrong URL" and
     "token or network problem" are reported with different messages
   - Use a subclass + SQLState per situation: malformed =
     `SQLNonTransientConnectionException`(08001) / authentication failure =
     `SQLInvalidAuthorizationSpecException`(28000) / SQL syntax error =
     `SQLSyntaxErrorException`(42000) / retries exhausted =
     `SQLTransientConnectionException`(08006) / not implemented =
     `SQLFeatureNotSupportedException`(0A000)
7. **URL compatibility with the reference implementations is intentionally absent** (state this in one line in design.md
   so it is not mistaken for an oversight)

## 5. Design Guidelines (Idiomatic Kotlin JDBC Implementation)

### Source Layout

```
src/main/kotlin/<own package>/
├── D1Driver.kt              // java.sql.Driver implementation
├── D1Connection.kt
├── D1Statement.kt / D1PreparedStatement.kt
├── D1ResultSet.kt / D1ResultSetMetaData.kt / D1DatabaseMetaData.kt
├── internal/
│   ├── D1HttpClient.kt      // java.net.http wrapper, including retries
│   ├── Json.kt              // in-house minimal JSON parser/writer
│   └── Unsupported.kt       // shared handling of unimplemented methods
└── resources/META-INF/services/java.sql.Driver   // ServiceLoader registration
```

- Delegate unimplemented methods with `by` to a default implementation (every method throws
  `SQLFeatureNotSupportedException`) and override only what is supported
- Register the driver both through ServiceLoader (`META-INF/services/java.sql.Driver`) and through
  `DriverManager.registerDriver` at class initialization. `DriverManager` only instantiates the drivers it finds
  with ServiceLoader and does not register them, so one of the two alone is not enough for discovery (checked
  `DriverManager.ensureDriversInitialized` in JDK 21; found while implementing change B, 2026-08-11).
  What JDBC 4.0 made unnecessary is `Class.forName` **on the caller side**, not the
  registration block on the driver side
- Override methods that return null by specification with an explicit `?` (guards against platform types)
- Model the D1 API with data classes + sealed classes (success/error expressed with exhaustive `when` checking)
- `DatabaseMetaData.getDriverName()` returns `Cloudflare D1 JDBC Driver for JetBrains IDEs`, so that the
  supported scope (§1) is self-declared on the connection information screen and in logs (implemented in change C)

### Ideas to Adopt from the Reference Implementations (Read to Learn Only; No Copying)

1. Retries: read-only queries (SELECT/EXPLAIN/WITH) only, on HTTP 429/5xx, exponential backoff, at most 3 times
2. PRAGMA interception: return static responses for PRAGMAs that D1 does not support (`journal_mode`, etc.) so IDE introspection passes
3. Internal table exclusion: hide `_cf_*` / `sqlite_*` from schema listings
4. `getImportedKeys()` / `getCrossReference()` through `PRAGMA foreign_key_list`
5. Cache `PRAGMA table_info` results and clear the cache on DDL
6. Quote table names passed to PRAGMAs (SQL injection protection)
7. `meta.last_row_id` → `getGeneratedKeys()`, `meta.changes` → `executeUpdate()`

## 6. Test Strategy

Test dependencies are outside the zero-dependency rule. Three layers built around Kotest.

1. **Property-based tests (always run)**: kotest-property
   - Round-trip property of the in-house JSON parser (most important), escapes, Unicode, nesting depth, huge numbers
   - SQL classifier (read-only detection), PRAGMA identifier quoting, type affinity detection
   - Pin the shrunk minimal counterexample as an example-based test to prevent regressions
2. **Example-based unit tests (always run)**: Kotest FunSpec + MockWebServer
   - Script D1 API success, `errors[]`, and 429/5xx responses, and verify retry counts, PRAGMA interception,
     generated keys, update counts, and internal table exclusion. Requires baseUrl injection (§4-5)
3. **Integration tests (only when environment variables are present)**: gated with `enabledIf` on the presence of `CLOUDFLARE_API_TOKEN`
   - Connection, CRUD, and `getImportedKeys()` against real D1 (`d1-jdbc-driver-test`)

### Managing Verification Data (Claude Manages It; the User Does Not Load Data by Hand)

- Integration test fixtures: created and dropped in each test's setup/teardown. Table names carry a
  prefix such as `it_` + run ID so collisions and leftovers are tolerated
- Data for visual checks in DataGrip: implemented as a committed seed script (`seed.sql` or a seed
  Gradle task). A fixed schema with foreign keys, various type affinities, and non-ASCII strings that
  can be rebuilt any number of times
- The user's role is to review the seed content and check it visually in DataGrip

### Final Check in DataGrip (Host Side, Manual)

1. `./gradlew shadowJar` → `build/libs/*-all.jar` must be visible from the host
2. DataGrip → Data Sources → add a Driver → register it under Custom JARs (the Driver class is detected
   automatically through ServiceLoader). URL template `jdbc:cloudflare:d1://{database}`,
   User = account_id, Password = API token
3. Check that foreign keys appear in the schema tree and `_cf_*` is hidden

## 7. Decisions Left to Implementation Sessions

- Concrete jvmTarget value: check the DataGrip JBR version and fix it (§1)
- List of query parameter candidates: organize in change B's design.md (§4-4)
- Behavior of multiple statements in one REST `/query` request: **measured against real D1 (2026-08-12)**.
  The batch design in change C assumes this result
  - **Atomic**: when a later statement fails (constraint violation or syntax error), earlier statements are rolled
    back too. The same implicit transaction as Workers `batch()`
  - On success, `result[]` has one element per statement (each with its own `meta.changes` / `last_row_id`)
    → maps directly to the `int[]` of `executeBatch()`. If a SELECT is mixed in, rows are returned in that
    statement's `results`
  - On failure, `result[]` is empty and `errors[]` holds one error. The index of the failing statement
    is not returned
  - **The API rejects parameters + multiple statements** (code 7400 "params with multiple statements
    is not supported") → only plain `Statement.executeBatch()` can be mapped to one multi-statement request.
    `PreparedStatement` batches need split requests (non-atomic) or another approach
  - Remaining observation: whether DataGrip's grid Submit uses `executeBatch()` (observe during change C's
    visual check in DataGrip)
- DataGrip smoke test on a real installation: **done, Test Connection green (2026-08-12)**. The change B
  shaded JAR was registered as a Custom JAR, and Driver class auto-detection, URL parsing, authentication,
  and `isValid()` (SELECT 1) were confirmed
  - Finding: Test Connection calls `Connection.getWarnings()` and reports Failed if that returns
    `0A000` → the three warnings methods (Connection / Statement / ResultSet) were changed to
    "return null". In contrast, `0A000` from `getMetaData()` is tolerated and Test Connection continues,
    showing "DBMS: UNKNOWN (no ver.)" (expected to be resolved in change C)
  - **Handover to change C**: the behavior that the warnings chain is always empty is not yet in the main
    spec. Add it as a requirement in change C's `jdbc-driver-connection` delta spec
  - Change C's visual check in DataGrip does not need to repeat the connection check; it can focus on
    verifying the schema tree (table list, foreign keys, hidden `_cf_*`) and grid editing
- Findings against real D1 during change C implementation (2026-08-12):
  - **SELECT on `sqlite_master` works** → table listing for metadata uses this path
  - **D1 has no way to report its version**: `sqlite_version()` / `sqlite_source_id()` answer
    "not authorized to use function", and `PRAGMA compile_options` is rejected with `SQLITE_AUTH`.
    Therefore `getDatabaseProductVersion()` was made a fixed value that returns `unknown` without querying
    (to avoid adding a round trip that always fails to every connection; change C design.md D6)
  - **PRAGMA availability measured**: D1 accepts `foreign_keys` / `page_size` /
    `recursive_triggers` / `table_info` / `foreign_key_list` / `index_list` / `table_list`.
    `journal_mode` / `encoding` / `locking_mode` / `auto_vacuum` / `synchronous` /
    `temp_store` / `busy_timeout` / `cache_size` / `user_version` / `schema_version` /
    `application_id` / `max_page_count` / `database_list` / `collation_list` /
    `function_list` / `module_list` / `freelist_count` are rejected with `SQLITE_AUTH`
    → the static response table was narrowed to "only the rejected ones" (`table_xinfo` / `index_info` /
    `index_xinfo` are accepted)
  - **DataGrip's grid DML generation is decided by "the DBMS name reported at run time" and
    is not changed by the Dialect setting** (real installation, 2026-08-12): with the DBMS unknown, it generates
    an UPDATE with a table alias without `AS`, which SQLite rejects. Options → Dialect in the driver
    settings affects completion and highlighting, not DML generation
    → **adopted reporting `getDatabaseProductName()` = `SQLite`** (an experiment confirmed that
    Test Connection and grid-editing Submit of multiple rows and columns succeed).
    The reported version is the fixed value 3.45.1, based on measurement (everything up to 3.45 jsonb works;
    3.48 if() does not). getDriverName() and the README carry the identification that "it is really D1".
    The SQLite driver duplication approach considered temporarily became unnecessary and was dropped. A single-cell
    change in grid Submit is sent with `PreparedStatement.executeUpdate()` (not executeBatch).
    Submit of multiple rows and columns was also confirmed with the official build (the internal sending paths
    were not observed, but behavior is unaffected). The "UNKNOWN" label next to Test Connection is a fixed
    classification DataGrip applies to custom drivers and cannot be changed by the driver (harmless)
  - **Without a reported namespace, the schema tree does not appear** (real DataGrip, 2026-08-12):
    even with Test Connection green, if both `getCatalogs()` and `getSchemas()` are empty, DataGrip cannot
    create a node to hang tables under, never calls `getTables`, and the tree stays empty
    → report a single schema `main`, and set `TABLE_SCHEM` to `main` in every listing row
    (change C design.md D1-2)
  - **DataGrip's grid Submit always wraps in a transaction** (real installation, 2026-08-12):
    even with Tx: Auto and a single-cell change, it unconditionally calls `setAutoCommit(false)` → DML → `commit()`.
    It does not look at the `supportsTransactions()` = false report, and no IDE setting avoids it.
    Grid editing cannot work under change B's "reject disabling" behavior, so
    **the behavior was changed to accept it** (a change to a reviewed decision, approved by the user).
    commit succeeds as a no-op (not a lie, because each statement is already final when sent).
    In addition, **Submit also unconditionally calls a defensive rollback right after the transaction starts
    (before the DML)** (confirmed by stack trace), so rollback was refined to "throw only after a write was
    executed while auto-commit was disabled" (a rollback with nothing to undo truthfully "undoes nothing",
    so it succeeds; change C design.md D4-2 / the MODIFIED requirement of
    `jdbc-driver-connection`). `getCatalog` / `getSchema` / isolation level / cursor holdability on
    `Connection`; `setFetchSize` / `setMaxRows` / `setQueryTimeout` / type reporting on `Statement`;
    `getRow` / `isBeforeFirst` / `getType` on `ResultSet`; and 18 type-reporting methods on
    `ResultSetMetaData` were all unimplemented.
    The IDE calls these on every grid render, so they were implemented in change C
    (zero 0A000 across 177 `DatabaseMetaData` methods and 21 `ResultSetMetaData` methods)

## 8. Reference Links

- Cloudflare D1 HTTP API: https://developers.cloudflare.com/api/resources/d1/
- OpenSpec: https://github.com/Fission-AI/openspec
- JDBC 4.3 (java.sql): https://docs.oracle.com/en/java/javase/21/docs/api/java.sql/module-summary.html
- java.net.http.HttpClient: https://docs.oracle.com/en/java/javase/21/docs/api/java.net.http/java/net/http/HttpClient.html
- Kotest: https://kotest.io/ / Property Testing: https://kotest.io/docs/proptest/property-based-testing.html
- MockWebServer: https://github.com/square/okhttp/tree/master/mockwebserver
- Reference implementations (design ideas only; no code copying):
  https://github.com/afkfish/d1-jdbc-driver / https://github.com/isaac-mcfadyen/d1-jdbc-driver
- Claude Code Desktop SSH sessions: https://code.claude.com/docs/ja/desktop#ssh-sessions
- Source article for the SSH connection setup (in Japanese): https://thinkami.hatenablog.com/entry/2026/08/08/220427
