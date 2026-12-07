# jdbc-statement-resultset delta

## ADDED Requirements

### Requirement: Batch execution of statements

A statement MUST provide the batch APIs (`addBatch(sql)` / `clearBatch()` / `executeBatch()`).
Batch execution MUST send the recorded SQL statements to D1 as 1 multi-statement request and return
the update count of each statement in an array in recorded order
(1 multi-statement request to D1 returns a result per statement. Measured, PLAN.md §7).
A D1 multi-statement request is atomic (a mid-way failure also rolls back the earlier statements),
so when any statement fails, the effects of no statement in the batch remain, and a
`BatchUpdateException` MUST be thrown. D1 does not return the index of the statement that failed, so
the update count array of the exception MUST NOT fabricate success or failure at specific positions.
After batch execution and after batch clear, the recorded SQL MUST be empty. Executing an empty
batch returns an empty array and MUST NOT send a request.

#### Scenario: Executing multiple statements together

- **WHEN** 3 INSERT statements are added with addBatch and executeBatch is called
- **THEN** 1 multi-statement request is sent, and an update count array of length 3 is returned in statement order

#### Scenario: Failure of a statement in the middle

- **WHEN** executeBatch runs on a 3-statement batch in which the 2nd statement violates a constraint
- **THEN** `BatchUpdateException` is thrown, and the effects of no statement, including the 1st, remain

#### Scenario: Empty batch

- **WHEN** executeBatch is called without adding SQL
- **THEN** an empty array is returned and no request is sent

### Requirement: Retrieving generated keys

When an update execution requests the return of generated keys (`RETURN_GENERATED_KEYS`), the
statement MUST return the `meta.last_row_id` returned by D1 as a 1-row, 1-column result set from the
generated key retrieval API (`getGeneratedKeys()`) (point 7 of PLAN.md §5).
After an execution that did not request generated keys, and after an execution in which
`last_row_id` was not obtained, an empty result set MUST be returned. It MUST NOT return null.

#### Scenario: Generated key after INSERT

- **WHEN** an INSERT is executed requesting generated keys while D1 returns `meta.last_row_id = 42`, and the generated keys are retrieved
- **THEN** a result set with 1 row is returned, and its value is 42

#### Scenario: After an execution without the request

- **WHEN** an update is executed without requesting generated keys, and the generated keys are retrieved
- **THEN** an empty result set is returned

### Requirement: Static responses to PRAGMAs unsupported by D1

For PRAGMA statements that JetBrains IDE introspection issues and that D1 does not accept
(`journal_mode`, etc.), a statement MUST return a static result that is plausible for SQLite instead
of throwing (point 2 of PLAN.md §5). PRAGMAs that are given static responses MUST NOT be sent to D1.
PRAGMAs that are not given static responses and that D1 accepts (`table_info` / `foreign_key_list`,
etc.) MUST be sent to D1 as ordinary statements.

#### Scenario: Executing an unsupported PRAGMA

- **WHEN** `PRAGMA journal_mode`, which D1 does not accept, is executed as a query
- **THEN** a static 1-row result set is returned and no HTTP request is sent

#### Scenario: Passing through a supported PRAGMA

- **WHEN** `PRAGMA table_info('users')` is executed as a query
- **THEN** that PRAGMA is sent to D1 and the result is returned as is

### Requirement: Statement execution settings

A statement MUST NOT throw unsupported exceptions for execution settings (max rows, query timeout,
fetch size, fetch direction, max field size, statement pooling, escape processing, close on
completion) and their queries.

Settings that change results MUST actually take effect.

- **Max rows**: 0 means no limit. With a positive value, the number of rows in the returned result
  set MUST NOT exceed that value. It must not be ignored on the grounds that D1 always returns all
  rows
- **Query timeout**: 0 means the default. With a positive value, that number of seconds MUST
  actually be used as the time limit for 1 request

Advisory settings that do not change results (fetch size, statement pooling) only need to be accepted
and reported back when queried. Settings that differ from actual behavior (a fetch direction other
than forward, value truncation) MUST NOT succeed and MUST throw an exception. Negative values MUST
throw an exception.

A statement MUST report forward-only, read-only, and close at commit as the type, concurrency, and
cursor holdability of the result sets it creates.

#### Scenario: Max rows takes effect

- **WHEN** max rows is set to 2 and a query is executed while D1 returns 3 rows
- **THEN** at most 2 rows can be read

#### Scenario: Advisory setting

- **WHEN** the fetch size is set and then queried
- **THEN** the value that was set is returned and no exception is thrown

#### Scenario: Rejecting a setting that differs from reality

- **WHEN** setting the fetch direction to something other than forward is attempted
- **THEN** an exception is thrown

### Requirement: Querying the cursor position of a result set

A result set MUST NOT throw unsupported exceptions for queries about the current cursor position
(current row number, whether before the first row, after the last row, on the first row, on the last
row) and for reports of type, concurrency, and cursor holdability. JetBrains IDEs call these while
drawing the result grid.

The current row number MUST be 1-based, returning 0 before the first row and after the last.
For a result set with no rows at all, both "before the first row" and "after the last row" MUST
return false. Queries on a closed result set MUST throw an exception.

#### Scenario: Position changes during traversal

- **WHEN** the current row number and position checks are queried while advancing through a result set with 3 rows
- **THEN** before advancing it is 0 and "before the first row", after the 1st advance 1 and "on the first row", after the 3rd advance 3 and "on the last row", and after going past the end 0 and "after the last row"

#### Scenario: Position in an empty result set

- **WHEN** position checks are queried on a result set with 0 rows
- **THEN** both "before the first row" and "after the last row" are false

### Requirement: Type reporting in result set metadata

Result set metadata MUST return, for each column, the JDBC type code, type name, value class name,
and display size. D1 does not include the declared types of columns in results, so these may be
inferred from the types of the values actually returned (integer → integer type, real → floating
point type, boolean → boolean type, strings and all-NULL columns → string type).

Reports that cannot be determined from the result set (nullability, precision, scale, name of the
source table) MUST NOT be answered by guessing, and MUST return the values that JDBC defines as
"unknown". The nullability in a column's definition is handled by column enumeration in
`jdbc-database-metadata`.

These reports MUST NOT throw unsupported exceptions. JetBrains IDEs call them for every column each
time they draw the result grid, so if even one throws, the display of results itself stops. An
out-of-range column number MUST throw an exception.

#### Scenario: Type inference from values

- **WHEN** the metadata of a result set containing integer, real, string, and boolean columns is queried for types
- **THEN** the type codes of integer, floating point, string, and boolean types are returned respectively, with the corresponding type names and class names

#### Scenario: All-NULL column

- **WHEN** the type of a column that is NULL in every row is queried
- **THEN** the string type is returned and no exception is thrown

#### Scenario: Reports that cannot be determined

- **WHEN** the nullability, precision, and source table name of a column are queried
- **THEN** values meaning "unknown" are returned respectively and no exception is thrown

#### Scenario: Out-of-range column number

- **WHEN** the type is queried with a nonexistent column number
- **THEN** an exception is thrown

### Requirement: Warnings chain of statements and result sets

The warnings query (`getWarnings`) of statements and result sets MUST always return null while they
are open, and MUST NOT throw an unsupported exception
(because JetBrains IDEs check warnings after execution. From verification on a real DataGrip in
change B).
Clearing warnings (`clearWarnings`) MUST succeed as a no-op.

#### Scenario: Checking warnings after execution

- **WHEN** the warnings of the statement and result set are queried after executing a query
- **THEN** both return null and no exception is thrown
