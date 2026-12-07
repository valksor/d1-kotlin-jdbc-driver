## Purpose

Defines the entry point of the JDBC driver - accepting, parsing, and validating JDBC URLs, the
resolution rules for connection information (account_id / API token / base URL to connect to), how
the driver is registered, and the behavior of the lifecycle and validity check of connection objects.

## ADDED Requirements

### Requirement: Driver registration and discovery

Users MUST be able to use the driver without explicit class loading (`Class.forName`). To that end,
the driver MUST be discovered and instantiated by ServiceLoader through the
`META-INF/services/java.sql.Driver` included in the distributable, and MUST register itself with
`DriverManager.registerDriver` during its own class initialization.

These two are both halves of the same registration mechanism. `DriverManager` only instantiates
drivers found by ServiceLoader and does not register them, so with either one alone the driver is
not discovered by `DriverManager`. The driver implementation class MUST be public and constructible
without arguments. The same class MUST NOT be registered more than once.

#### Scenario: Retrieval through DriverManager

- **WHEN** the driver is on the classpath and `DriverManager.getDriver("jdbc:cloudflare:d1://<UUID>")` is called
- **THEN** this driver is returned without explicit class loading

#### Scenario: Connection through DriverManager

- **WHEN** `DriverManager.getConnection(url, account_id, API token)` is called
- **THEN** a connection is obtained without explicit class loading

#### Scenario: Preventing duplicate registration

- **WHEN** `DriverManager.getDrivers()` is enumerated with the driver loaded
- **THEN** there is only 1 registration of this driver

### Requirement: Detecting URLs meant for this driver

The driver MUST accept a URL as meant for itself only when it starts with `jdbc:cloudflare:d1:`.
For any other URL, the acceptance check MUST return false, and a connection request MUST return
"no connection" without throwing (the JDBC contract. PLAN.md §4-6). When the URL is null, the
acceptance check MUST return false. Subprotocol matching MUST be case-insensitive.

#### Scenario: URL for another driver

- **WHEN** the acceptance check and a connection request are made with `jdbc:postgresql://localhost/db`
- **THEN** the acceptance check returns false, and the connection request returns no connection (null) without throwing

#### Scenario: URL for this driver

- **WHEN** the acceptance check is made with `jdbc:cloudflare:d1://<valid UUID>`
- **THEN** the acceptance check returns true

#### Scenario: Case differences

- **WHEN** the acceptance check is made with `JDBC:CLOUDFLARE:D1://<valid UUID>`
- **THEN** the acceptance check returns true

### Requirement: Extracting and validating database_id from the URL

The host part of the URL (immediately after `jdbc:cloudflare:d1://`) MUST be the database_id, and
the driver MUST validate at connection time that it is in UUID format.
A format that includes account_id in the URL MUST NOT be accepted. When database_id is empty or not
in UUID format, an exception that identifies a URL format error MUST be thrown at connection time
(PLAN.md §4-2 and §4-6). A path consisting only of a trailing slash
(`jdbc:cloudflare:d1://<UUID>/`) may be allowed, but any other path element MUST be an error.
A format that includes the API token in the URL MUST NOT be provided (PLAN.md §4-3).

#### Scenario: Valid database_id

- **WHEN** connecting with `jdbc:cloudflare:d1://3f1a2b4c-5d6e-4f70-8a91-b2c3d4e5f607`
- **THEN** that value is used as database_id, and no exception about the URL format occurs

#### Scenario: database_id that is not a UUID

- **WHEN** connecting with `jdbc:cloudflare:d1://not-a-uuid`
- **THEN** the connection fails, and an exception identifying a URL format error is thrown (nothing is sent over the network)

#### Scenario: Empty database_id

- **WHEN** connecting with `jdbc:cloudflare:d1://`
- **THEN** the connection fails, and an exception identifying that database_id was not specified is thrown

#### Scenario: Unexpected path element

- **WHEN** connecting with `jdbc:cloudflare:d1://<UUID>/extra`
- **THEN** the connection fails, and an exception identifying a URL format error is thrown

### Requirement: Resolving credentials

The driver MUST obtain account_id from the `user` connection property and the API token from
`password` (to correspond to DataGrip's user name and password fields. PLAN.md §4-3). For
programmatic use, an equivalent path through the `accountId` / `apiToken` properties MUST be
provided. When the same information is given through both paths with different values, the
connection MUST be refused rather than silently adopting either one.
When account_id or the API token cannot be resolved, an exception that identifies which one is
missing MUST be thrown.

#### Scenario: Connecting with user / password

- **WHEN** connecting with account_id in `user` and the API token in `password`
- **THEN** that account_id and API token are used for D1 API calls

#### Scenario: Connecting with accountId / apiToken

- **WHEN** connecting with only the `accountId` / `apiToken` properties, without `user` / `password`
- **THEN** the connection is made with those values

#### Scenario: Conflicting values between the two paths

- **WHEN** connecting with different values for `user` and `accountId`
- **THEN** the connection fails, and an exception identifying that the values conflict is thrown

#### Scenario: Missing API token

- **WHEN** connecting with only account_id and no API token
- **THEN** the connection fails, and an exception identifying that the API token is missing is thrown (the exception message contains no secrets other than account_id)

### Requirement: Injecting the base URL

The base URL to connect to MUST be overridable only through the `baseUrl` connection property, and
MUST be `https://api.cloudflare.com` when omitted. Specifying the base URL through query parameters
or the path of the JDBC URL MUST NOT be accepted
(to avoid creating an attack surface where a crafted URL redirects where the token is sent. PLAN.md §4-5).

#### Scenario: Override through a property

- **WHEN** connecting with a mock server URL in `baseUrl` and executing a query
- **THEN** all HTTP requests are sent to that mock server

#### Scenario: Rejecting override through the URL query

- **WHEN** connecting with `jdbc:cloudflare:d1://<UUID>?baseUrl=https://evil.example`
- **THEN** the connection fails, and no request is sent to `https://evil.example`

### Requirement: Rejecting unknown connection settings

The driver MUST NOT accept unrecognized connection property keys or JDBC URL query parameters.
In either case, an exception containing the offending key name MUST be thrown (to prevent typos in
settings from being silently ignored. PLAN.md §4-6).
This change defines no query parameters, so every URL with a query string is an error
(PLAN.md §4-4).

#### Scenario: Misspelled property key

- **WHEN** connecting with a `baseURL` (misspelled) property
- **THEN** the connection fails, and the exception message contains the unrecognized key name `baseURL`

#### Scenario: URL with a query parameter

- **WHEN** connecting with `jdbc:cloudflare:d1://<UUID>?retries=5`
- **THEN** the connection fails, and the exception message contains the unrecognized parameter name `retries`

### Requirement: Behavior when establishing a connection

Establishing a connection MUST complete with only format validation of the URL and connection
information, and MUST NOT send HTTP requests to check network reachability or the validity of the
token.
This separates "URL or settings mistakes" from "token or network problems" into different operations
(connection establishment and validity check) (PLAN.md §4-6).

#### Scenario: The connection succeeds if the format is correct

- **WHEN** connecting with an unreachable base URL and a formally correct URL and connection information
- **THEN** establishing the connection itself succeeds, and no HTTP request at all is sent

### Requirement: Connection validity check

The connection validity check MUST actually send `SELECT 1` to D1 and return valid (true) only when
it succeeds (PLAN.md §4-6). For a closed connection it MUST return false. When the timeout argument
is negative, it MUST throw an exception. It MUST NOT throw because of authentication or network
failures, and MUST return false instead.

#### Scenario: Valid connection

- **WHEN** the validity check runs while D1 returns a success response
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

Closing a connection MUST be idempotent. Operations that need resources, such as creating a
statement on a closed connection, MUST throw an exception. When a connection is closed, the unclosed
statements and result sets created from it MUST also be closed.

#### Scenario: Double close

- **WHEN** a connection is closed twice
- **THEN** the second close does not throw either, and subsequent queries of the closed state return true

#### Scenario: Creating a statement from a closed connection

- **WHEN** creating a statement from a closed connection is attempted
- **THEN** an exception is thrown

#### Scenario: Cascading close on connection close

- **WHEN** a connection is closed while a statement and a result set are open
- **THEN** that statement and result set are also in the closed state

### Requirement: Handling of transaction control

The D1 HTTP query API does not provide transactions spanning multiple requests, so a connection MUST
always be auto-commit (autoCommit = true).
A request to disable auto-commit MUST NOT pretend to succeed, and MUST throw an exception that
signals it is unsupported. A request to set auto-commit to true MUST succeed as a no-op. Explicit
commit and rollback requests MUST throw an exception that signals they are unsupported.

#### Scenario: Querying auto-commit

- **WHEN** the auto-commit setting of a connection is queried
- **THEN** true is returned

#### Scenario: Disabling auto-commit

- **WHEN** setting auto-commit to false is attempted
- **THEN** an exception signaling it is unsupported is thrown, and the setting remains true

#### Scenario: Explicit commit

- **WHEN** a commit or rollback is requested
- **THEN** an exception signaling it is unsupported is thrown

### Requirement: Driver self-reporting

The driver MUST return its major and minor versions, and JDBC compliance (`jdbcCompliant()`) MUST
return false (because it has not passed the tests for full compliance).

#### Scenario: Compliance report

- **WHEN** the driver's JDBC compliance is queried
- **THEN** false is returned
