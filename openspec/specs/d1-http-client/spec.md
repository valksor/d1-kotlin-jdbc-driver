# d1-http-client Specification

## Purpose

Defines the behavior of the HTTP client layer (request construction, authentication, retries, error
classification) that sends SQL queries to the Cloudflare D1 HTTP API and returns results whose success
or failure is distinguished by type. The JDBC layer (change B onward) talks to D1 only through this layer.

## Requirements

### Requirement: Query request construction

The client MUST accept a SQL statement and a list of bind parameters and send an HTTP POST to
`{baseUrl}/client/v4/accounts/{account_id}/d1/database/{database_id}/query`.
The request has an `Authorization: Bearer <API token>` header and `Content-Type: application/json`,
and the body MUST be JSON containing the SQL statement and the parameters.
The client MUST NOT call Cloudflare API endpoints other than those under `/accounts/`
(including `/user/*` endpoints) (PLAN.md §4-3).

#### Scenario: Sending SQL and parameters

- **WHEN** a query is executed with SQL `SELECT * FROM t WHERE id = ?` and parameters `[1]`
- **THEN** exactly one POST is sent to the endpoint above, with the Bearer authentication header and a JSON body containing the SQL and the parameters

### Requirement: Modeling successful responses

From a successful D1 API response (HTTP 200 and `success: true`), the client MUST extract
the row data (`result[].results`) and the execution metadata (`changes` /
`last_row_id` / `rows_read` / `rows_written` etc. in `meta`) and return them
as a result that represents success.
The types of row values (integer, real, string, null) MUST be exposed
with their JSON types preserved.

#### Scenario: Successful SELECT

- **WHEN** D1 returns a successful response containing 2 result rows and meta
- **THEN** the caller receives the column name to value data for 2 rows and each meta field as a success result

### Requirement: Modeling API errors

The client MUST return a D1 API error response (`success: false`, or HTTP 4xx
containing `errors[]`) as a result that represents failure and retains
the error codes and messages.
Success and failure are distinguished at the type level, and callers
MUST be able to check branch exhaustiveness statically.

#### Scenario: SQL syntax error

- **WHEN** D1 returns an error response containing `errors: [{"code": 7500, "message": "..."}]`
- **THEN** the caller receives a failure result retaining code 7500 and the message, distinguishable by type from a success result

#### Scenario: Uninterpretable response

- **WHEN** the D1 API response body is invalid JSON or does not have the expected structure
- **THEN** the caller receives a failure that identifies the cause (an exception or an error result), and it is not silently treated as an empty result

### Requirement: Classifying read-only queries

The client MUST classify read-only queries by the first meaningful keyword
of the SQL statement. Statements starting with SELECT / EXPLAIN / WITH are read-only,
and all others are not read-only. The classification is case-insensitive and MUST skip
leading whitespace and SQL comments
(`--` line comments and `/* */` block comments).

#### Scenario: SELECT with comments

- **WHEN** `/* hint */ -- note\n  select 1` is classified
- **THEN** it is classified as read-only

#### Scenario: Mutating statements

- **WHEN** `INSERT INTO t VALUES (1)` and `UPDATE t SET a=1` are classified
- **THEN** both are classified as not read-only

### Requirement: Retrying read-only queries

When a read-only query fails with HTTP 429 or 5xx, the client MUST retry
up to 3 times with exponential backoff.
Queries that are not read-only MUST NOT be retried, whatever the HTTP status
(to prevent double execution; PLAN.md §5). When every retry up to the limit fails,
the client MUST return to the caller a failure that is identifiable
as retry exhaustion.

#### Scenario: SELECT that succeeds after a 429

- **WHEN** D1 returns 429 on the first attempt and 200 (success) on the second while executing a SELECT
- **THEN** the client retries automatically and the caller receives a success result (2 sends in total)

#### Scenario: Retry exhaustion

- **WHEN** D1 returns 5xx 4 times in a row (initial attempt + 3 retries) while executing a SELECT
- **THEN** sending stops after 4 attempts in total and a failure representing retry exhaustion is returned

#### Scenario: INSERT is not retried

- **WHEN** D1 returns 503 while executing an INSERT
- **THEN** nothing is resent (1 send in total) and a failure is returned

### Requirement: Injecting baseUrl

The client's base URL MUST be injectable at construction time,
and the default MUST be `https://api.cloudflare.com`.
This makes unit testing against a mock server possible (PLAN.md §4-5).

#### Scenario: Pointing the client at a mock server

- **WHEN** a client is created with a local mock server URL as baseUrl
- **THEN** all requests are sent to that mock server

### Requirement: No secret leakage

The client MUST NOT include the API token
in exception messages, toString output, or logs.

#### Scenario: Exception on authentication failure

- **WHEN** a request is made with an invalid token and the failure result or exception is converted to a string
- **THEN** the string does not contain the token value
