# jdbc-prepared-statement delta

## Purpose

Defines the external behavior of `PreparedStatement` - the rules for binding parameters to SQL with
placeholders, the execution APIs, retention and reuse of parameters, and batch execution (split into
requests, non-atomic).

## ADDED Requirements

### Requirement: Placeholders and parameter binding

A connection MUST be able to create a prepared statement from SQL containing the placeholder `?`.
A prepared statement MUST be able to bind strings, integers (int / long), reals (double / float),
booleans, and NULL by 1-based parameter number, and at execution it MUST send the bind values to D1
as parameters together with the SQL statement. Bind values MUST NOT be sent by embedding them into
the SQL string. An out-of-range parameter number (0 or less, or greater than the number of
placeholders) MUST throw an exception.
Generic binding (`setObject`) MUST accept the types above and null, and throw an exception for
unsupported types.

#### Scenario: Execution with bindings

- **WHEN** a query is executed on `SELECT * FROM t WHERE id = ? AND name = ?` with the integer 5 bound to number 1 and the string `Taro` bound to number 2
- **THEN** the SQL statement and the parameter list `[5, "Taro"]` are sent to D1, and no values are embedded in the SQL string

#### Scenario: Binding NULL

- **WHEN** NULL is bound to number 1 of `INSERT INTO t (name) VALUES (?)` and it is executed as an update
- **THEN** null is sent as the parameter

#### Scenario: Out-of-range parameter number

- **WHEN** binding to parameter number 2 on SQL with one placeholder
- **THEN** an exception is thrown

### Requirement: Refusing execution with unset parameters

A prepared statement MUST NOT be executed until parameters are set for all placeholders. When
execution is requested with a parameter unset, an exception MUST be thrown without sending a request
to D1.

#### Scenario: Executing while unset

- **WHEN** SQL with 2 placeholders is executed with only number 1 bound
- **THEN** an exception is thrown and no HTTP request is sent

### Requirement: Retaining and clearing parameters

Bound parameters MUST be retained after execution and be reusable when the same prepared statement
is executed again. After clearing parameters (`clearParameters`), all placeholders MUST return to
unset. Re-binding the same number MUST replace the previous value.

#### Scenario: Reuse on re-execution

- **WHEN** a prepared statement that was bound and executed is executed again without re-binding
- **THEN** the same parameters are sent the second time

#### Scenario: Execution after clearing

- **WHEN** execution happens after clearing without binding
- **THEN** an exception is thrown

### Requirement: Execution APIs of prepared statements

A prepared statement MUST execute the SQL given at preparation with the no-argument execution APIs
(`executeQuery()` / `executeUpdate()` / `execute()`), and the behavior of their return values, result
sets, and update counts MUST follow the requirements of `jdbc-statement-resultset`.
Calling an execution API that takes an SQL string argument on a prepared statement MUST throw an
exception (the JDBC contract).

#### Scenario: Rejecting execution with an SQL argument

- **WHEN** the query execution API that takes an SQL string is called on a prepared statement
- **THEN** an exception is thrown

### Requirement: Reporting parameter metadata

A prepared statement MUST return parameter metadata (`getParameterMetaData`) and MUST NOT throw an
unsupported exception (because JetBrains IDEs may call it while preparing a grid editing Submit).
The parameter count MUST be the number of placeholders.
D1 provides no parameter type information, so type queries MUST return the values that JDBC defines
to mean "unknown". A query for an out-of-range parameter number MUST throw an exception.

#### Scenario: Reporting the count and unknowns

- **WHEN** the parameter metadata of a prepared statement with 2 placeholders is obtained
- **THEN** parameter count 2 is returned, type and nullability queries return values that mean "unknown", and no exception is thrown

### Requirement: Batch execution of prepared statements

A prepared statement batch (the no-argument `addBatch()`) MUST record the full set of bind values at
that moment as a batch item. Batch execution (`executeBatch()`) MUST execute the recorded items in
recorded order and return the update count of each item in an array in the same order.
The D1 API does not accept sending multiple statements with parameterized SQL, so each item is sent
as a separate request - therefore the batch as a whole is not atomic (the effects of earlier items
are not undone by a later failure), and when an item in the middle fails, a `BatchUpdateException`
holding the update counts of the successful items MUST be thrown. After batch execution and after
batch clear (`clearBatch()`), the recorded items MUST be empty.
Executing an empty batch MUST return an empty array.

#### Scenario: Executing a batch

- **WHEN** 3 sets of parameters are added with addBatch to a prepared INSERT and executeBatch is called
- **THEN** 3 requests are sent in recorded order, and an update count array of length 3 is returned

#### Scenario: Failure of an item in the middle

- **WHEN** executeBatch runs on a 3-item batch in which the 2nd item violates a constraint
- **THEN** `BatchUpdateException` is thrown, and the effect of the 1st item is not undone

#### Scenario: Empty batch

- **WHEN** executeBatch is called without adding any items
- **THEN** an empty array is returned and no request is sent
