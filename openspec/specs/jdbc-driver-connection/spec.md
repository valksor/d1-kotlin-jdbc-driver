# jdbc-driver-connection Specification

## Purpose

Defines the entry point of the JDBC driver: accepting, parsing and validating the JDBC URL, the rules
for resolving connection settings (account_id / API token / base URL), how the driver is registered,
and the lifecycle and validity check behavior of the connection object.

## Requirements

### Requirement: Driver registration and discovery

Users MUST be able to use this driver without explicit class loading
(`Class.forName`). To that end, the driver MUST be discovered and instantiated by ServiceLoader
through the `META-INF/services/java.sql.Driver` file included in the distribution, and also be
registered with `DriverManager.registerDriver`
during its own class initialization.

These two are both halves of one registration mechanism. `DriverManager` only instantiates the
drivers it finds with ServiceLoader and does not register them, so with only one of the two
`DriverManager` does not discover the driver. The driver implementation class MUST be public and
constructible without arguments. The same class
MUST NOT be registered more
than once.

#### Scenario: Obtaining through DriverManager

- **WHEN** the driver is on the classpath and `DriverManager.getDriver("jdbc:cloudflare:d1://<UUID>")` is called
- **THEN** this driver is returned without explicit class loading

#### Scenario: Connecting through DriverManager

- **WHEN** `DriverManager.getConnection(url, account_id, API token)` is called
- **THEN** a connection is obtained without explicit class loading

#### Scenario: Preventing duplicate registration

- **WHEN** `DriverManager.getDrivers()` is enumerated with the driver loaded
- **THEN** this driver is registered exactly once

### Requirement: Recognizing URLs addressed to this driver

The driver MUST accept a URL as addressed to itself only when it starts with
`jdbc:cloudflare:d1:`.
For any other URL, the acceptance check returns false, and a connection request
MUST return "no connection" without throwing
(the JDBC contract; PLAN.md §4-6). When the URL is null, the acceptance check
MUST return false.
Subprotocol matching is case-insensitive (MUST).

#### Scenario: URL addressed to another driver

- **WHEN** the acceptance check and a connection request are made with `jdbc:postgresql://localhost/db`
- **THEN** the acceptance check returns false, and the connection request returns no connection (null) without throwing

#### Scenario: URL addressed to this driver

- **WHEN** the acceptance check is made with `jdbc:cloudflare:d1://<valid UUID>`
- **THEN** the acceptance check returns true

#### Scenario: Different letter case

- **WHEN** the acceptance check is made with `JDBC:CLOUDFLARE:D1://<valid UUID>`
- **THEN** the acceptance check returns true

### Requirement: Extracting and validating database_id from the URL

The host part of the URL (immediately after `jdbc:cloudflare:d1://`) MUST be the database_id,
and the driver MUST validate at connect time that it is in UUID format.
A format that includes account_id in the URL MUST NOT be accepted. When the database_id
is empty or not in UUID format, connecting MUST throw an exception that identifies
a URL format error
(PLAN.md §4-2 and §4-6). A path consisting only of a trailing slash
(`jdbc:cloudflare:d1://<UUID>/`) may be allowed, but any other path element
MUST be an error. A format that includes the API token in the URL
MUST NOT be provided (PLAN.md §4-3).

#### Scenario: Valid database_id

- **WHEN** connecting with `jdbc:cloudflare:d1://3f1a2b4c-5d6e-4f70-8a91-b2c3d4e5f607`
- **THEN** that value is used as the database_id and no URL format exception occurs

#### Scenario: Non-UUID database_id

- **WHEN** connecting with `jdbc:cloudflare:d1://not-a-uuid`
- **THEN** the connection fails with an exception that identifies a URL format error (nothing is sent over the network)

#### Scenario: Empty database_id

- **WHEN** connecting with `jdbc:cloudflare:d1://`
- **THEN** the connection fails with an exception showing that no database_id was specified

#### Scenario: Unexpected path element

- **WHEN** connecting with `jdbc:cloudflare:d1://<UUID>/extra`
- **THEN** the connection fails with an exception that identifies a URL format error

### Requirement: Resolving credentials

The driver MUST take the account_id from the `user` connection property and the API token
from `password` (to match the user name and password fields of DataGrip;
PLAN.md §4-3). For programmatic use, an equivalent route through the `accountId` / `apiToken`
properties MUST be provided. When the same item is given through both routes with
different values, the connection MUST be refused instead of silently picking one.
When the account_id or API token cannot be resolved, an exception that identifies which one
is missing MUST be thrown.

#### Scenario: Connecting with user / password

- **WHEN** connecting with the account_id as `user` and the API token as `password`
- **THEN** that account_id and API token are used for D1 API calls

#### Scenario: Connecting with accountId / apiToken

- **WHEN** connecting with only the `accountId` / `apiToken` properties, without `user` / `password`
- **THEN** the connection uses those values

#### Scenario: Conflicting values across the two routes

- **WHEN** connecting with different values for `user` and `accountId`
- **THEN** the connection fails with an exception showing that the values conflict

#### Scenario: Missing API token

- **WHEN** connecting with only the account_id and no API token
- **THEN** the connection fails with an exception showing that the API token is missing (the exception message contains no secrets other than the account_id)

### Requirement: Injecting the base URL

The base URL MUST be overridable only through the `baseUrl` connection property,
and when omitted it MUST be `https://api.cloudflare.com`. Specifying the base URL through
query parameters or the path of the JDBC URL
MUST NOT be accepted
(so that a crafted URL cannot create an attack surface that redirects where the token is sent; PLAN.md §4-5).

#### Scenario: Override through the property

- **WHEN** connecting with a mock server URL as `baseUrl` and executing a query
- **THEN** all HTTP requests are sent to that mock server

#### Scenario: Rejecting an override through the URL query

- **WHEN** connecting with `jdbc:cloudflare:d1://<UUID>?baseUrl=https://evil.example`
- **THEN** the connection fails and no request is sent to `https://evil.example`

### Requirement: Rejecting unknown connection settings

The driver MUST NOT accept unrecognized connection property keys or
JDBC URL query parameters.
In either case, an exception containing the offending key name
MUST be thrown (to prevent configuration typos from being silently ignored; PLAN.md §4-6).
This change defines no query parameters at all, so every URL with a query string
is an error (PLAN.md §4-4).

#### Scenario: Mistyped property key

- **WHEN** connecting with a `baseURL` (misspelled) property
- **THEN** the connection fails and the exception message contains the unrecognized key name `baseURL`

#### Scenario: URL with a query parameter

- **WHEN** connecting with `jdbc:cloudflare:d1://<UUID>?retries=5`
- **THEN** the connection fails and the exception message contains the unrecognized parameter name `retries`

### Requirement: Behavior when establishing a connection

Establishing a connection completes with only format validation of the URL and connection settings,
and MUST NOT send HTTP requests to check network reachability
or token validity.
This separates "URL or configuration mistakes" from "token or network problems" into different
operations (connecting and validity checking) (PLAN.md §4-6).

#### Scenario: Connecting succeeds when the format is correct

- **WHEN** connecting with an unreachable base URL and a well-formed URL and connection settings
- **THEN** establishing the connection succeeds and no HTTP request is sent

### Requirement: Connection validity check

The validity check MUST actually send `SELECT 1` to D1 and return valid
(true) only when it succeeds (PLAN.md §4-6). For a closed connection it
MUST return false. A negative timeout argument
MUST throw an exception. Authentication or network failures
MUST NOT cause an exception,
and false MUST be returned.

#### Scenario: Valid connection

- **WHEN** the validity check runs while D1 returns a successful response
- **THEN** `SELECT 1` is sent and true is returned

#### Scenario: Authentication failure

- **WHEN** the validity check runs while D1 returns an authentication error
- **THEN** false is returned and no exception is thrown

#### Scenario: Closed connection

- **WHEN** the validity check runs after the connection is closed
- **THEN** false is returned

#### Scenario: Negative timeout

- **WHEN** the validity check runs with a timeout of -1
- **THEN** an exception is thrown

### Requirement: Connection lifecycle

Closing a connection MUST be idempotent. Operations on a closed connection that need resources,
such as creating a statement, MUST throw an exception. When a connection is closed,
the unclosed statements and result sets created from it MUST also be closed.

#### Scenario: Double close

- **WHEN** a connection is closed twice
- **THEN** the second close does not throw, and later queries of the closed state return true

#### Scenario: Creating a statement from a closed connection

- **WHEN** creating a statement from a closed connection is attempted
- **THEN** an exception is thrown

#### Scenario: Cascading close on connection close

- **WHEN** the connection is closed while a statement and result set are still open
- **THEN** that statement and result set are also closed

### Requirement: Handling of transaction control

The D1 HTTP query API provides no transactions spanning multiple requests, so actual
execution is always auto-commit and each statement takes effect as soon as it is sent.

However, grid editing (Submit) in JetBrains IDEs unconditionally uses the call sequence
"disable auto-commit -> DML -> commit", regardless of the transaction mode setting
(Tx: Auto) or the number of changes (even a single cell) (confirmed on a real DataGrip,
2026-08-12; no IDE setting avoids this). Rejecting the disable request would make grid editing
unusable, so the connection has to behave as follows.

- A request to disable auto-commit (`setAutoCommit(false)`) MUST be accepted
  and succeed. After accepting it, the execution behavior where each statement takes effect when sent
  MUST NOT change
- Querying the auto-commit setting MUST return the last value that was set
- A commit request while auto-commit is disabled MUST succeed as a no-op
  (each statement is already final when executed, so reporting "everything is committed" is always true).
  A commit request during auto-commit MUST throw an exception (the JDBC contract)
- Rollback requests are handled according to whether success would be a lie. In an interval where
  no statement that may write has been executed since disabling, there is nothing to undo and
  "undoing nothing" is true, so it MUST succeed as a no-op
  (grid Submit unconditionally calls a defensive rollback right after starting a transaction,
  so throwing here would make Submit itself fail). A rollback after a statement that may write
  has been executed MUST NOT pretend to succeed, and
  MUST throw an exception showing that the effects of executed statements
  are not undone. This is the line that upholds the principle of
  "do not pretend things can be undone". Succeeding as a no-op would lead the host and the user
  to believe that "the changes were reverted". The interval ends on commit or on a change of the
  auto-commit setting, and
  the record is reset (MUST)

#### Scenario: Same call sequence as grid Submit

- **WHEN** `setAutoCommit(false)` -> `rollback()` (defensive cleanup) -> execution of an update statement -> `commit()` -> `setAutoCommit(true)` are called in this order
- **THEN** all succeed, and the update statement is sent to D1 at execution time without waiting for commit

#### Scenario: Querying auto-commit

- **WHEN** the auto-commit setting is queried right after connecting and after `setAutoCommit(false)`
- **THEN** true and false are returned respectively

#### Scenario: Disabling auto-commit

- **WHEN** auto-commit is set to false and an update statement is executed
- **THEN** the setting succeeds, and the update statement is sent to D1 at execution time without waiting for a commit

#### Scenario: Explicit commit

- **WHEN** a commit is requested while auto-commit is disabled / a commit is requested while auto-commit is still on
- **THEN** the former succeeds as a no-op without sending a request, and the latter throws an exception

#### Scenario: Rollback with nothing to undo

- **WHEN** auto-commit is disabled and a rollback is requested without executing a write (or after executing only reads)
- **THEN** it succeeds as a no-op and no request is sent

#### Scenario: Rejecting a rollback

- **WHEN** a rollback is requested after executing an update statement while auto-commit is disabled
- **THEN** an exception is thrown, and its message shows that the effects of executed statements remain

#### Scenario: Commit ends the interval

- **WHEN** an update statement is executed while disabled, committed, and then a rollback is requested
- **THEN** the rollback succeeds as a no-op

### Requirement: Driver self-description

The driver MUST return its major and minor version,
and JDBC compliance (`jdbcCompliant()`) MUST return false
(because it has not passed the tests for full compliance).

#### Scenario: Compliance declaration

- **WHEN** the driver's JDBC compliance is queried
- **THEN** false is returned

### Requirement: Connection warning chain

The connection warning query (`getWarnings`) MUST always return null while the connection is open
and MUST NOT throw an unsupported-feature exception.
Clearing warnings (`clearWarnings`) MUST succeed as a no-op.
Querying warnings on a closed connection MUST throw an exception (the JDBC contract).

JetBrains IDEs call `getWarnings` during Test Connection, and if it throws `SQLFeatureNotSupportedException`
(`0A000`) the connection test itself fails (confirmed on a real DataGrip in change B, 2026-08-12.
The implementation was fixed in change B, and this requirement specifies that behavior).

#### Scenario: Checking warnings on an open connection

- **WHEN** warnings are queried right after connecting
- **THEN** null is returned and no exception is thrown

#### Scenario: Checking warnings on a closed connection

- **WHEN** warnings are queried after the connection is closed
- **THEN** an exception is thrown

### Requirement: Getting metadata from a connection

Getting connection metadata (`getMetaData`) MUST return a working `DatabaseMetaData`
and MUST NOT throw an unsupported-feature exception.
The behavior of the returned metadata follows `jdbc-database-metadata`. Getting metadata
from a closed connection MUST throw an exception.

#### Scenario: Getting metadata

- **WHEN** the metadata is obtained from an open connection and the driver name is queried
- **THEN** no unsupported-feature exception is thrown, and the driver name defined by `jdbc-database-metadata` is returned

### Requirement: Connection settings and state queries

For the queries a JDBC host uses to examine the nature of a connection (catalog name, schema name,
transaction isolation level, cursor holdability, client info, type map,
network timeout, native SQL conversion, unwrapping), the connection
MUST NOT throw an unsupported-feature exception. JetBrains IDEs call these right after connecting and
every time results are displayed, so if even one throws, the operation stops there.

For items whose concept D1 does not have, values that reflect reality MUST be returned as follows.

- Catalog name: null (set requests are ignored and succeed)
- Schema name: `main` (consistent with the single-schema declaration of `jdbc-database-metadata`.
  Set requests are ignored and succeed)
- Transaction isolation level: "no transactions"
- Cursor holdability: "close cursors at commit"
- Client info and type map: empty

A request to set the transaction isolation level MUST be accepted as a no-op
for any standard JDBC level (the grid Submit of JetBrains IDEs sets it when starting a
transaction. D1 executes each request atomically and serially, so whatever level is requested,
actual behavior never falls below it, and JDBC also permits substituting levels).
After accepting it, the query MUST still return the actual state, "no transactions".
A non-standard value MUST throw an exception.

On the other hand, settings that would pretend to a state different from actual behavior (such as
holding cursors over commit) MUST throw an exception instead of succeeding. Native SQL conversion
does not interpret JDBC escape syntax, so it MUST return the input unchanged.

#### Scenario: Querying absent concepts

- **WHEN** the catalog name, schema name and client info are queried
- **THEN** null, `main` and empty are returned respectively, and no exception is thrown

#### Scenario: Accepting an isolation level setting

- **WHEN** a standard isolation level (READ_COMMITTED etc.) is set and then queried
- **THEN** the setting succeeds and the query returns "no transactions"

#### Scenario: Rejecting a setting that differs from reality

- **WHEN** setting cursor holdability over commit is attempted
- **THEN** an exception is thrown and the setting does not change

#### Scenario: Ignoring a catalog setting

- **WHEN** a catalog name is set and then queried
- **THEN** no exception is thrown and the query result remains null

### Requirement: Creating statements with a specified result set type

The connection MUST provide the statement creation APIs that take a result set type, concurrency
and cursor holdability. The only result set this driver can create is
"forward-only, read-only, close at commit", and a specification that matches it
MUST be accepted.

A non-matching specification (scrollable, updatable, held over commit) MUST NOT be silently
downgraded, and MUST throw an exception.
Pretending to offer an updatable result set would silently lose edits the host makes through the result set.

#### Scenario: Specifying a supported type

- **WHEN** a statement is created with forward-only and read-only specified
- **THEN** a statement is returned and no exception is thrown

#### Scenario: Specifying an unsupported type

- **WHEN** a statement is created with an updatable result set specified
- **THEN** an exception is thrown

### Requirement: Creating prepared statements

The connection MUST be able to create a prepared statement from SQL with placeholders
(behavior follows `jdbc-prepared-statement`). Creation with a generated-key option
(`RETURN_GENERATED_KEYS` / `NO_GENERATED_KEYS`)
MUST also be accepted. Creation from a closed connection MUST throw an exception.

#### Scenario: Creating a prepared statement

- **WHEN** `prepareStatement("SELECT * FROM t WHERE id = ?")` is called on an open connection
- **THEN** a prepared statement is returned and no exception is thrown

#### Scenario: Creating from a closed connection

- **WHEN** creating a prepared statement on a closed connection is attempted
- **THEN** an exception is thrown
