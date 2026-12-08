# Change B: One vertical JDBC slice - Design

## Context

Change A completed the JSON codec, `D1HttpClient` (including retries), and the SQL classifier in
`dev.valksor.d1jdbc.internal` (see proposal.md for the motivation; the four delta specs are the
source of truth for requirements).
This change puts the `java.sql.*` implementation on top of them and builds one vertical slice in
which a `SELECT` reaches a real D1 from `DriverManager`.

The core of this design is **the JDBC URL specification in §1**. Once published, the URL imposes
backward compatibility, and the DataGrip setup procedure (README of change C) also depends on it, so
it is reviewed here before the implementation spreads (PLAN.md §3 change B). §1 is a transcription
of the settled items in PLAN.md §4, made concrete enough to implement; differences from PLAN.md are
stated in D3 and D5.

## Goals / Non-Goals

**Goals:**

- Reduce the JDBC URL specification to a single reviewable table that the implementation, tests, and
  README can all refer to
- Use the `internal/` layer API almost as is, with a structure in which the JDBC layer does nothing
  but "conversion"
- Concentrate the handling of unimplemented methods in one place, so that change C adds features
  just by adding `override`s
- Introduce integration tests as "an additional layer that runs only where a token exists", without
  breaking the always-green `./gradlew test`

**Non-Goals:**

- Performance optimization (connection pooling, row streaming, fetch size). D1 returns all rows in
  1 request, and this change keeps all rows in memory
- Full JDBC 4.3 compliance. `jdbcCompliant()` returns false
- Implementation of URL query parameters (§9 only enumerates the candidates)

## Decisions

### 1. Final form of the JDBC URL specification [approved in review 2026-08-11, transcribed from PLAN.md §4]

#### 1-1. Format

```
jdbc:cloudflare:d1://<database_id>
```

| Element | Content |
| --- | --- |
| Subprotocol | `jdbc:cloudflare:d1:` (multiple colon-separated parts based on the product name, the same convention as `jdbc:oracle:thin:`). Matching is case-insensitive |
| Host part | database_id (UUID format). **Required** |
| Path | Only empty or `/` is allowed. Anything else is an error |
| Query | **Always an error** (this change defines none. See §9) |
| User info part (`user:pass@`) | **Error** (so that the token is never put in the URL) |
| account_id | Not included in the URL |

The author name does not appear in the URL; it is expressed in the package name
`dev.valksor.d1jdbc` (PLAN.md §4-1).

#### 1-2. Connection properties (all recognized keys)

| Key | Meaning | Required | Default |
| --- | --- | --- | --- |
| `user` | account_id | Yes (alternative to `accountId`) | — |
| `password` | API token | Yes (alternative to `apiToken`) | — |
| `accountId` | account_id (equivalent path for programmatic use) | same as above | — |
| `apiToken` | API token (same as above) | same as above | — |
| `baseUrl` | Base URL to connect to | — | `https://api.cloudflare.com` |

Every key other than these 5 is an error (key names are matched case-sensitively; `baseURL` is an
error).

#### 1-3. Exception assignment (PLAN.md §4-6)

| Cause | Exception | SQLState |
| --- | --- | --- |
| Invalid URL or property format | `SQLNonTransientConnectionException` | `08001` |
| Authentication or authorization failure | `SQLInvalidAuthorizationSpecException` | `28000` |
| SQL syntax or semantic error | `SQLSyntaxErrorException` | `42000` |
| Retry exhaustion, connection failure, server error | `SQLTransientConnectionException` | `08006` |
| Uninterpretable response | `SQLNonTransientConnectionException` | `08000` |
| Unimplemented feature | `SQLFeatureNotSupportedException` | `0A000` |

`08000` is an addition not in the PLAN.md §4-6 table (an uninterpretable response can be treated
neither as an "invalid format" nor as a "transient failure", so the generic SQLState of the
connection exception class was assigned).
[approved in review 2026-08-11] The alternatives considered were folding it into `08006` (users keep
retrying in vain) and folding it into `08001` (misleads users into suspecting their own settings).

#### 1-4. Token handling

- Both token types (User API Token / Account API Token) are supported without distinction. The
  driver therefore calls only the D1 API under `/accounts/` and never uses the `/user/*` family
  (`/user/tokens/verify`, etc.) (PLAN.md §4-3. Already a requirement in the `d1-http-client` spec of
  change A)
- Global API Key (`X-Auth-Email` / `X-Auth-Key`) is not supported

#### 1-5. Incompatibility with the reference implementations

The driver **is intentionally not URL-compatible** with the d1-jdbc-driver of afkfish /
isaac-mcfadyen (PLAN.md §4-7). No migration path for existing URLs is provided. This is not an
oversight; the subprotocol and the way credentials are passed were decided independently according
to this driver's policy (no token in the URL, match DataGrip's Password field).

### 2. Parse URLs by hand (do not rely on `java.net.URI`)

From the point of view of `URI`, `jdbc:cloudflare:d1://<uuid>` is an opaque URI with scheme `jdbc`,
so extracting the host part would take the extra work of stripping the prefix and parsing again.
In addition, which characters `URI` allows in a host name is implementation-dependent, and its error
messages for non-UUID input are hard for users to understand. After the prefix is stripped, a simple
scan is enough - "presence of `?` or `#` → presence of a user info part (`@`) → split on `/`" - so
the parser is hand-written. UUID validation does not rely on `java.util.UUID.fromString`
(`fromString` also accepts input with loose digit counts) and explicitly matches the `8-4-4-4-12`
hexadecimal format. The parser is a pure function (`String` + `Properties` → connection settings or
failure) that does not touch the network, so PBT and example tests can cover it thoroughly.

### 3. Credential precedence: report conflicts as errors instead of resolving them silently [addition to PLAN.md, approved in review 2026-08-11]

`DriverManager.getConnection(url, user, password)` passes user/password packed into Properties, so
`user`/`password` and `accountId`/`apiToken` can coexist in the same `Properties`.
PLAN.md §4-3 says "state the precedence in design.md", but this design uses **an error when the
values disagree, not a simple precedence**.

- Only one specified → use it
- Both specified with identical values → use that value
- Both specified with different values → refuse the connection with `08001`

Reason: with precedence, silent mix-ups occur, such as "the DataGrip Password field was fixed, but
`apiToken` on the Advanced tab wins and the old token is sent".
Consistent with the policy of treating unknown keys as errors (PLAN.md §4-6), the design leans
toward avoiding silent mix-ups.
The alternative (always prefer `user`/`password`) is simpler to implement but cannot detect the
accident above.

### 4. Establishing a connection does not touch the network. `isValid()` checks reachability

`connect()` only validates the URL and property format and builds the settings object; it sends no
HTTP request. This separates "a mistake in the URL or settings (`connect()` fails immediately with
`08001`)" from "a token or network problem (`isValid()` is false, or `28000` / `08006` at query
execution)" into different operations (PLAN.md §4-6).
`isValid()` actually sends `SELECT 1`, swallows exceptions, and reduces the outcome to true/false
(per the JDBC contract, it throws only when the argument is negative).

The alternative (send `SELECT 1` inside `connect()` to check reachability) has the advantage that
DataGrip's Test Connection finishes in one step, but it adds a round trip to every connection and
collapses the failure reason into "cannot connect". JetBrains' Test Connection calls `isValid()`, so
the advantage of separation is preferred.

### 5. Transactions: `setAutoCommit(false)` throws [addition to PLAN.md, approved in review 2026-08-11]

The D1 HTTP query API takes 1 statement per request and offers no transactions spanning multiple
requests. Therefore autoCommit is fixed to true, and `setAutoCommit(false)` / `commit()` /
`rollback()` fail with `0A000`.

The alternative is to "silently ignore `setAutoCommit(false)` and stay true", but that leaves an
application believing its updates are protected by transaction boundaries when they are not. The
design leans toward surfacing failures early. Choosing "Manual commit" mode in the IDE results in an
error, which is faithful to reality, and the README of change C states it explicitly.

### 6. Unimplemented methods: hand-write a delegate that throws from every method and delegate with `by`

For each of `java.sql.Connection` / `Statement` / `ResultSet` / `ResultSetMetaData`, provide an
implementation class in which every method throws `SQLFeatureNotSupportedException` (`0A000`, with
the interface name and method name in the message); the main class delegates to it with `by` and
`override`s only the supported methods (PLAN.md §5). The delegate classes live in `internal/` and
are not part of the public API.

The alternative, a dynamic proxy (`java.lang.reflect.Proxy` + `InvocationHandler`), takes less code
but is rejected because (a) it goes through reflection, which adds handling for the shaded JAR and
future runtime environments, (b) "which methods are overridden" is not statically visible, and
(c) it departs from the `by` delegation policy of PLAN.md §5. The delegates take a lot of
hand-writing, but only once, and change C only needs to add `override`s.

Note that `getMetaData()` (`DatabaseMetaData`) belongs to change C, so in this change it throws
`0A000` per the delegate's default behavior. Among `unwrap` / `isWrapperFor` and queries such as
`Connection.getSchema`, those for which JDBC does not permit exceptions get a minimal implementation
in the main class.

As an exception, there are 6 methods that use the JDK default implementation as is
(`beginRequest` / `endRequest` / `enquoteLiteral` / `enquoteIdentifier` /
`isSimpleIdentifier` / `enquoteNCharLiteral`). The JDBC specification defines the first 2 as
"no-op hints", and throwing could break hosts that have a connection pool. For the last 4 the JDK
provides correct implementations, so using them benefits users more than throwing. All the other
328 methods throw `0A000`, and a test that scans every method through reflection automatically
detects missing generation.

### 6-2. Driver registration needs both ServiceLoader and a static initializer [correction to PLAN.md §5, found during implementation]

PLAN.md §5 and `openspec/config.yaml` said "driver registration is ServiceLoader only (no static
initialization hack needed)", but this is incompatible with the JDK implementation.
`DriverManager.ensureDriversInitialized()` (JDK 21) **only instantiates** the `java.sql.Driver`
implementations found by ServiceLoader and does not call `registerDriver`.
The `registeredDrivers` searched by `getDriver` / `getConnection` is filled only by
`DriverManager.registerDriver()`, so without a static initializer the driver is never registered
(measured as well: ServiceLoader succeeded, but `getDrivers()` was empty).

The driver therefore has both of the following.

1. `META-INF/services/java.sql.Driver` - lets ServiceLoader discover and instantiate the class
2. `DriverManager.registerDriver(D1Driver())` at class initialization - performs the actual
   registration

What JDBC 4.0 made unnecessary is `Class.forName("...Driver")` **on the user side**, not the
registration block on the driver side. The PostgreSQL / MySQL / SQLite drivers all take this form
without exception. So the static initializer is not a "hack" but one half of the registration
mechanism, and the requirement was rewritten in the spec as "users do not need to load the class
explicitly".

In Kotlin, the `init` block of a `companion object` runs from the `<clinit>` of the outer class, so
it has the same meaning as a Java static block. Only one instance is registered, and creating
`D1Driver()` by hand does not cause double registration.

### 7. Minimal addition to the internal layer for exception conversion: failures carry the HTTP status

Distinguishing authentication failure (`28000`) from SQL errors (`42000`) takes more than the codes
in `errors[]` (Cloudflare's error code system is thinly documented, and depending on a code table is
fragile).
So `D1QueryResult.Failure` carries the HTTP status code, and the JDBC layer decides in the following
order.

1. HTTP 401 / 403 → `SQLInvalidAuthorizationSpecException` (`28000`)
2. Any other failure with `errors[]` → `SQLSyntaxErrorException` (`42000`, with the D1 code set as
   the vendor code)
3. `D1RetryExhaustedException` / `D1ServerErrorException` / `D1TransportException`
   → `SQLTransientConnectionException` (`08006`)
4. `D1ResponseFormatException` → `SQLNonTransientConnectionException` (`08000`)

Adding a field to `Failure` does not change the requirements of the `d1-http-client` spec of change
A (that spec does not require the HTTP status to be hidden), so no delta spec is written.
The order puts the status first so that authentication errors do not turn into an SQL matter.
SQLState `42000` (syntax error or access rule violation) is a broad class that also covers things
like a missing table, so assigning all D1 `errors[]` to it was judged reasonable.

### 8. Value type conversion: "keep the JSON type and convert toward the requested type"

The `JsonValue` of change A (`JsonLong` / `JsonDouble` / `JsonString` / `JsonBoolean` /
`JsonNull`) is held as is for row data and converted when `getXxx` is called (the conversion table
in spec `jdbc-statement-resultset` is the source of truth). Column values are not normalized to Java
types in advance because `getString` and `getLong` need different information (the integer/real
distinction); this is how the JDBC side benefits from change A's D4 (separating Long and Double).

Columns whose value is a `JsonArray` / `JsonObject` (D1 returns BLOBs as arrays of integers) throw
`0A000`. Returning a half-baked string conversion would make broken data look like a correct value
in DataGrip. BLOB support is left to a future change.

### 9. Whether `execute()` has a result set: "are there rows, or is the statement read-only"

D1 responses return `results: []` for write statements too, so the response alone cannot distinguish
"a SELECT with 0 rows" from "an UPDATE". So change A's SQL classifier (`SqlClassifier.isReadOnly`)
is also used, and there is a result set when **there is at least one row, or the statement is
classified as read-only**. The classifier is the same one used for the retry decision, so no new
decision logic is added.

`executeQuery` / `executeUpdate`, on the other hand, are lenient (`executeQuery` returns an empty
result set even for a write statement, and `executeUpdate` returns 0 changed rows even for a
SELECT). The strict JDBC contract is "throw for an inappropriate statement", but D1 gives no
reliable basis for the decision, and rejecting a correct query because the classifier misjudged it
does more harm. IDE consoles use `execute()`, so the practical impact is small.

### 10. Integration tests are not a separate source set; they are gated with `enabledIf`

They are separated by package under `src/test/kotlin/.../integration/`, and each spec is disabled
with Kotest's `enabledIf` based on the presence of `CLOUDFLARE_API_TOKEN` (PLAN.md §6-3).
They are not a separate Gradle source set or task so that a single `./gradlew test` means "run if
present, skip if absent", and CI (change C) needs only the same command. Table names are `it_` + a
suffix unique to each run, and each spec runs `DROP TABLE IF EXISTS` in `afterSpec`. Connection
information is read from environment variables, and its values do not appear in assertion messages
or logs.

The coverage of the integration tests is limited to checking the vertical slice: connect →
`SELECT 1` → `CREATE TABLE` → `INSERT` → `SELECT` (values per type and NULL) → `DROP TABLE`.

### 11. Candidate future query parameters (PLAN.md §4-4. Not implemented)

This change implements no query parameters and treats all of them as errors. The candidates that may
be needed in the future are below. None of them is a D1 API option; they are **settings for driver
behavior**. When one is introduced, decide for each whether it is "Properties only, or also exposed
in the URL query" (as with `baseUrl`, anything that affects the destination or authentication is
Properties only).

| Candidate | Content | Expected default |
| --- | --- | --- |
| `maxRetries` / `retryBackoff` | Retry count and intervals for read-only queries | 3 times / 250-500-1000ms |
| `connectTimeout` / `requestTimeout` | HTTP timeouts | 10 seconds / 60 seconds |
| `useRawEndpoint` | Use D1 `/raw` to preserve column order | false |
| `sessionMode` | D1 Sessions API (consistency mode for read replicas) | disabled |
| `hideInternalTables` | Exclusion of `_cf_*` / `sqlite_*` (accompanies the change C implementation) | true |
| `pragmaCacheTtl` | Caching of `PRAGMA table_info` results (change C) | enabled |

## Risks / Trade-offs

- [The URL specification cannot be changed after publication] → review it in this change, before the
  implementation spreads. §1 is the single source of truth, and the implementation, tests, and
  README all refer to it
- [All rows are held in memory] → D1 is an API that returns all rows in 1 request, so there is no
  choice. A large result set hits D1's limits before it hits the driver. Encouraging LIMIT is the
  user's responsibility
- [Rejecting conflicting credentials may stop some existing connection settings from working] →
  the driver is unpublished and has no existing users, so start strict. Relaxing later is backward
  compatible; the reverse is not
- [Throwing from `setAutoCommit(false)` makes some IDE modes unusable] → faithful to reality.
  The README of change C states "D1 does not support transactions"
- [The `execute()` decision depends on the accuracy of the SQL classifier] → even on a misjudgment,
  the effect is only that "a SELECT with 0 rows looks like an update count of 0"; data is not
  corrupted. Revisit the classifier's handling when adding PRAGMA support in change C
- [Integration tests depend on the state of the real D1] → `it_` prefix + unique suffix +
  `DROP TABLE IF EXISTS` in `afterSpec`. Leftovers do not block the next run
- [Detecting authentication errors relies on HTTP 401/403] → Cloudflare could still return an
  authentication error with another status. Even then it only falls to `42000`, the connection
  fails, and the D1 message is included in the exception, so users can reach the cause

## Open Questions

- The SQL types declared by `ResultSetMetaData` (`getColumnType` / `getColumnTypeName`): D1 does not
  return the declared type of columns, so this needs inference from values or a lookup with
  `PRAGMA table_info`. Decide in change C when DataGrip's grid display needs it (the spec of this
  change requires only column count and column names, so adding this later does not change existing
  requirements)
- Handling of `Statement.setQueryTimeout` / `setFetchSize`: currently `0A000`. Whether to ignore
  them and succeed is decided after observing DataGrip's actual behavior (change C)
- [Homework for change C] Experiment against a real D1 to see whether multiple statements in 1 REST
  `/query` request have the same atomicity as the Workers binding `batch()` (if even 1 statement
  fails, everything is rolled back), and if so, consider mapping `executeBatch()` to it in change
  C's batch design. Whether DataGrip's grid Submit (sending multiple row edits at once) benefits
  depends on whether DataGrip uses `executeBatch()` on Submit or calls `executeUpdate()` one
  statement at a time, so observe this in change C's visual verification in DataGrip. Note that
  "faking transactions" by buffering statements behind `setAutoCommit(false)` and sending them
  together at commit is not done, because it breaks the return value contract of `executeUpdate()`
  and read-your-writes (D5 stands)

> Names and external references were updated after this change was archived.
