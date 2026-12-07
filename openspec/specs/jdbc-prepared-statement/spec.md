# jdbc-prepared-statement Specification

## Purpose

Defines the external behavior of `PreparedStatement`: the rules for binding parameters to SQL with
placeholders, the execution APIs, retention and reuse of parameters, and batch execution
(split requests, non-atomic).

## Requirements

### Requirement: Placeholders and parameter binding

The connection MUST be able to create a prepared statement from SQL containing `?` placeholders.
Using 1-based parameter numbers, a prepared statement can bind strings, integers (int / long), reals (double / float),
booleans and NULL (MUST), and on execution it MUST send the bound values
to D1 as parameters together with the SQL statement. Values MUST NOT be sent by
embedding them into the SQL string. An out-of-range parameter number
(0 or less, or greater than the placeholder count) MUST throw an exception.
Generic binding (`setObject`) accepts the types above and null,
and MUST throw an exception for unsupported types.

#### Scenario: Execution with bindings

- **WHEN** integer 5 is bound to position 1 and string `Zoë` to position 2 of `SELECT * FROM t WHERE id = ? AND name = ?`, and the query is executed
- **THEN** the SQL statement and the parameter list `[5, "Zoë"]` are sent to D1, and no values are embedded in the SQL string

#### Scenario: Binding NULL

- **WHEN** NULL is bound to position 1 of `INSERT INTO t (name) VALUES (?)` and the update is executed
- **THEN** null is sent as the parameter

#### Scenario: Out-of-range parameter number

- **WHEN** a value is bound to parameter number 2 of SQL with one placeholder
- **THEN** an exception is thrown

### Requirement: Refusing execution with unset parameters

A prepared statement MUST NOT be executed until a parameter is set for every
placeholder. When execution is requested with a parameter unset, an exception
MUST be thrown without sending a request
to D1.

#### Scenario: Executing with a parameter unset

- **WHEN** SQL with 2 placeholders is executed with only position 1 bound
- **THEN** an exception is thrown and no HTTP request is sent

### Requirement: Retaining and clearing parameters

Bound parameters are retained after execution, and re-executing the same prepared statement
MUST be able to reuse them. After clearing parameters (`clearParameters`),
every placeholder MUST return to the unset state. Rebinding the same position
MUST replace the previous value.

#### Scenario: Reuse on re-execution

- **WHEN** a prepared statement that was bound and executed is executed again without rebinding
- **THEN** the second execution sends the same parameters

#### Scenario: Execution after clearing

- **WHEN** the statement is executed after clearing without binding
- **THEN** an exception is thrown

### Requirement: Prepared statement execution APIs

A prepared statement MUST execute the SQL given at preparation with the no-argument execution APIs
(`executeQuery()` / `executeUpdate()` / `execute()`),
and the behavior of return values, result sets and update counts
MUST follow the requirements of `jdbc-statement-resultset`.
Calling an execution API that takes a SQL string on a prepared statement
MUST throw an exception (the JDBC contract).

#### Scenario: Rejecting execution with a SQL argument

- **WHEN** a query execution API that takes a SQL string is called on a prepared statement
- **THEN** an exception is thrown

### Requirement: Reporting parameter metadata

A prepared statement MUST return parameter metadata (`getParameterMetaData`)
and MUST NOT throw an unsupported-feature exception (JetBrains IDEs may call it while preparing
a grid editing Submit). The parameter count MUST be the number of placeholders.
D1 provides no parameter type information, so type queries
MUST return the value JDBC defines to express "unknown". A query for an
out-of-range parameter number MUST throw an exception.

#### Scenario: Reporting the count and unknowns

- **WHEN** parameter metadata is obtained for a prepared statement with 2 placeholders
- **THEN** a parameter count of 2 is returned, type and nullability queries return the value representing "unknown", and no exception is thrown

### Requirement: Batch execution of prepared statements

A prepared statement batch (no-argument `addBatch()`) MUST record the full set of values bound at that
moment as a batch entry. Batch execution (`executeBatch()`)
MUST execute the recorded entries in the order recorded and return the update count of each entry
in an array in the same order. The D1 API does not accept multiple statements
with parameterized SQL, so each entry is sent as a separate request. The batch as a whole
is therefore not atomic (the effects of earlier entries are not undone when a later one fails),
and when an entry fails partway, a
`BatchUpdateException` that retains the update counts of the successful entries
MUST be thrown. After batch execution and after
clearing the batch (`clearBatch()`), the recorded entries MUST be empty.
Executing an empty batch MUST return an empty array.

#### Scenario: Executing a batch

- **WHEN** 3 sets of parameters are added with addBatch to an INSERT prepared statement and executeBatch is called
- **THEN** 3 requests are sent in the order recorded and an update count array of length 3 is returned

#### Scenario: Failure of an entry partway

- **WHEN** executeBatch is called on a 3-entry batch whose second entry violates a constraint
- **THEN** `BatchUpdateException` is thrown and the effect of the first entry is not undone

#### Scenario: Empty batch

- **WHEN** executeBatch is called without adding any entry
- **THEN** an empty array is returned and no request is sent
