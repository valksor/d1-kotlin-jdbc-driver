# d1-http-client delta spec

## Purpose

Defines the behavior of the HTTP client layer that sends SQL queries to the Cloudflare D1 HTTP API
and returns results that distinguish success and error by type (request construction,
authentication, retries, error classification). The JDBC layer (change B and later) communicates
with D1 only through this layer.

## ADDED Requirements

### Requirement: Query request construction

The client MUST accept an SQL statement and a list of bind parameters and send an HTTP POST to
`{baseUrl}/client/v4/accounts/{account_id}/d1/database/{database_id}/query`.
The request MUST have an `Authorization: Bearer <API token>` header and
`Content-Type: application/json`, and its body MUST be JSON containing the SQL statement and the
parameters.
The client MUST NOT call Cloudflare API endpoints other than those under `/accounts/`
(including the `/user/*` family) (PLAN.md §4-3).

#### Scenario: Sending SQL and parameters

- **WHEN** a query is executed with SQL `SELECT * FROM t WHERE id = ?` and parameters `[1]`
- **THEN** exactly 1 POST is sent to the endpoint above, with a Bearer authentication header and a JSON body containing the SQL and the parameters

### Requirement: Modeling success responses

From a D1 API success response (HTTP 200 and `success: true`), the client MUST extract the row data
(`result[].results`) and the execution metadata (`changes` / `last_row_id` / `rows_read` /
`rows_written`, etc. in `meta`) and return them as a result representing success. The types of row
values (integer, real, string, null) MUST be exposed with their JSON types preserved.

#### Scenario: Successful SELECT

- **WHEN** D1 returns a success response containing 2 result rows and meta
- **THEN** the caller receives, as a success result, the column name → value data for 2 rows and each meta field

### Requirement: Modeling API errors

The client MUST return a D1 API error response (`success: false`, or HTTP 4xx containing `errors[]`)
as a result representing failure that holds the error code and message. Success and failure MUST be
distinguished at the type level, so that callers can statically check that their branches are
exhaustive.

#### Scenario: SQL syntax error

- **WHEN** D1 returns an error response containing `errors: [{"code": 7500, "message": "..."}]`
- **THEN** the caller receives a failure result holding code 7500 and the message, distinguishable by type from a success result

#### Scenario: Uninterpretable response

- **WHEN** the D1 API response body is invalid JSON or does not have the expected structure
- **THEN** the caller receives a failure that reveals the cause (an exception or an error result), and it is not silently treated as an empty result

### Requirement: Read-only query detection

The client MUST detect read-only queries from the first meaningful keyword of the SQL statement.
Statements starting with SELECT / EXPLAIN / WITH are read-only; all others are not read-only.
Detection MUST be case-insensitive and MUST skip leading whitespace and SQL comments (`--` line
comments and `/* */` block comments).

#### Scenario: SELECT with comments

- **WHEN** `/* hint */ -- note\n  select 1` is classified
- **THEN** it is classified as read-only

#### Scenario: Write statements

- **WHEN** `INSERT INTO t VALUES (1)` and `UPDATE t SET a=1` are classified
- **THEN** both are classified as not read-only

### Requirement: Retrying read-only queries

When a read-only query fails with HTTP 429 or 5xx, the client MUST retry it up to 3 times with
exponential backoff in between.
Queries that are not read-only MUST NOT be retried, regardless of the HTTP status
(to prevent double execution. PLAN.md §5). When it keeps failing up to the retry limit, the client
MUST return to the caller a failure that is recognizable as retry exhaustion.

#### Scenario: SELECT that succeeds after a 429

- **WHEN** D1 returns 429 the first time and 200 (success) the second time for a SELECT
- **THEN** the client retries automatically and the caller receives a success result (2 sends in total)

#### Scenario: Retry exhaustion

- **WHEN** D1 returns 5xx 4 times in a row (the first attempt + 3 retries) for a SELECT
- **THEN** sending stops after 4 sends in total, and a failure representing retry exhaustion is returned

#### Scenario: INSERT is not retried

- **WHEN** D1 returns 503 for an INSERT
- **THEN** nothing is re-sent (1 send in total) and a failure is returned

### Requirement: baseUrl injection

The base URL that the client connects to MUST be injectable at construction time, and its default
MUST be `https://api.cloudflare.com`.
This makes unit tests against a mock server possible (PLAN.md §4-5).

#### Scenario: Redirecting to a mock server

- **WHEN** the client is created with the URL of a local mock server as baseUrl
- **THEN** all requests are sent to that mock server

### Requirement: No secret leakage

The client MUST NOT include the API token in exception messages, toString output, or logs.

#### Scenario: Exception on authentication failure

- **WHEN** a request is made with an invalid token and the failure result or exception is converted to a string
- **THEN** that string does not contain the token value
