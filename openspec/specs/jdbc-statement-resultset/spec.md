# jdbc-statement-resultset Specification

## Purpose

Defines the external behavior of JDBC statement (Statement) execution and result sets (ResultSet):
return values of the execution APIs, cursor movement, column access, the rules for converting JSON
values returned by D1 to JDBC types, NULL handling, and result set metadata.

## Requirements

### Requirement: Query execution

A statement MUST send the SQL passed to the query execution API (`executeQuery`) to D1 and return
the returned rows as a forward-only result set. Even with 0 rows, a result set
MUST be returned,
and null MUST NOT be returned.
When D1 returns an error, an exception MUST be thrown instead of returning a result set
(the exception type follows `jdbc-error-mapping`).

#### Scenario: SELECT with rows

- **WHEN** `SELECT id, name FROM t` is executed as a query while D1 returns 2 rows
- **THEN** a result set from which the 2 rows can be read in order is returned

#### Scenario: SELECT with no rows

- **WHEN** a query is executed while D1 returns 0 rows
- **THEN** an empty result set is returned, and the first cursor advance returns false

### Requirement: Update statement execution

A statement MUST send the SQL passed to the update execution API (`executeUpdate`) to D1 and return
the changed row count reported by D1 (`meta.changes`). When D1 reports no changed row count,
0 MUST be returned.

#### Scenario: Executing an INSERT

- **WHEN** `INSERT INTO t VALUES (1)` is executed as an update while D1 returns `meta.changes = 1`
- **THEN** the return value is 1

#### Scenario: Statement with no changed row count

- **WHEN** DDL is executed as an update while D1 includes no changed row count in `meta`
- **THEN** the return value is 0 and no exception is thrown

### Requirement: Generic execution and retrieving results

A statement executes SQL with the generic execution API (`execute`), and MUST return true when a
result set is obtained and false otherwise. When it returned true,
the result set accessor MUST return the result set and the update count accessor -1.
When it returned false, the result set accessor returns null and the update count accessor
MUST return the changed row count. D1 returns only one result per request, so
a request to move to the next result MUST always return false and close the current result set.

#### Scenario: Generic execution of SELECT

- **WHEN** `SELECT 1` is executed generically
- **THEN** true is returned, the result set accessor returns a result set, and the update count accessor returns -1

#### Scenario: Generic execution of UPDATE

- **WHEN** `UPDATE t SET a = 1` is executed generically while D1 returns `meta.changes = 3`
- **THEN** false is returned, the update count accessor returns 3, and the result set accessor returns null

#### Scenario: Moving to the next result

- **WHEN** a move to the next result is requested after generic execution
- **THEN** false is returned and the previous result set is closed

### Requirement: Result set cursor

The result set cursor moves forward only (MUST), and right after creation it
MUST be positioned before the first row.
An advance request MUST return true when there is a next row and false
when the end has been reached. Reading a column before the first row or after the last
MUST throw an exception.

#### Scenario: Scanning all rows

- **WHEN** an advance is requested 3 times on a 2-row result set
- **THEN** the first and second return true and the third returns false

#### Scenario: Column access before advancing

- **WHEN** a column is read without requesting any advance
- **THEN** an exception is thrown

### Requirement: Identifying columns

Result set columns MUST be addressable by 1-based column number.
An out-of-range column number MUST throw an exception. Columns MUST also be
addressable by name, and column name matching
MUST NOT be
case-sensitive. A column name that does not exist
MUST throw an exception containing that name.
When several columns share a name, it refers to the one with the smallest column number (MUST).
Column order MUST preserve the order in the row data
returned by D1.

#### Scenario: Access by column number

- **WHEN** column numbers 1 and 2 are read from the result of `SELECT id, name FROM t`
- **THEN** the values of `id` and `name` are returned respectively

#### Scenario: Column name with different case

- **WHEN** a value is read with `NAME` from a result with column name `name`
- **THEN** the value of the `name` column is returned

#### Scenario: Out-of-range column number

- **WHEN** column number 3 is read from a 2-column result
- **THEN** an exception is thrown

#### Scenario: Nonexistent column name

- **WHEN** a value is read with the nonexistent column name `missing`
- **THEN** an exception is thrown and its message contains `missing`

### Requirement: Value type conversion

A result set MUST convert the JSON values returned by D1 to the requested JDBC type
as follows.

- String getters: strings as is; integers, reals and booleans as their decimal or logical string form
- Integer getters (int / long): integers as is; reals with the fractional part truncated;
  strings that parse as numbers as their value. An exception when the magnitude does not fit the target type
- Real getters (double / float): integers and reals as is; strings that parse as numbers as their value
- Boolean getter: numbers are false for 0 and true otherwise. Strings are true for `true` / `1`,
  false for `false` / `0` / the empty string (case-insensitive), and an exception otherwise
- Generic getter (`getObject`): integers as Long, reals as Double, strings as String,
  booleans as Boolean, NULL as null

Reading a string that does not parse as a number as a number
MUST throw an exception. Reading a column whose value is a JSON array or object
MUST throw an exception that identifies it as unsupported
(support for BLOB etc. is out of scope for this change).

#### Scenario: Various reads of an integer value

- **WHEN** a column with value `42` is read as an integer, a real and a string
- **THEN** 42, 42.0 and `"42"` are returned respectively

#### Scenario: Integer read of a real

- **WHEN** a column with value `3.9` is read as an integer
- **THEN** 3 is returned

#### Scenario: Integer read of a non-numeric string

- **WHEN** a column with value `"abc"` is read as an integer
- **THEN** an exception is thrown

#### Scenario: Types from the generic getter

- **WHEN** integer, real, string and NULL columns are read with the generic getter
- **THEN** Long, Double, String and null are returned respectively

#### Scenario: Reading an array value

- **WHEN** a column whose value is a JSON array is read
- **THEN** an exception that identifies it as unsupported is thrown

### Requirement: NULL handling

When reading SQL NULL, getters that return objects MUST return null, and getters that return
primitives return zero values such as 0 / false. The API that asks whether
the last column read was NULL MUST report that correctly.
Its result MUST be updated on every column read.

#### Scenario: Reading a NULL column

- **WHEN** a NULL column is read as a string and then the NULL check is queried
- **THEN** null is returned and the NULL check returns true

#### Scenario: Updating the NULL check

- **WHEN** a non-NULL column is read after a NULL column and then the NULL check is queried
- **THEN** the NULL check returns false

### Requirement: Result set metadata

A result set MUST provide metadata that returns the column count and each column's name and label.
Column numbers are 1-based, and an out-of-range number MUST throw an exception.

#### Scenario: Column count and names

- **WHEN** metadata is obtained for the result of `SELECT id, name FROM t`
- **THEN** the column count is 2, column 1 is named `id`, and column 2 is named `name`

### Requirement: Statement and result set lifecycle

Closing a statement MUST be idempotent, and when a statement is closed, the result set it had open
MUST also be closed. When a new execution happens on a statement,
the previous result set MUST be closed. Execution on a closed statement and
column access on a closed result set MUST throw an exception.

#### Scenario: Closing a statement closes its result set

- **WHEN** a statement is closed while its result set is open
- **THEN** the result set is closed, and later column access throws

#### Scenario: Re-execution replaces the result set

- **WHEN** a query is executed twice in a row on the same statement
- **THEN** the first result set is closed and the second one is usable

#### Scenario: Execution on a closed statement

- **WHEN** a query is executed on a closed statement
- **THEN** an exception is thrown

### Requirement: Statement batch execution

A statement MUST provide the batch API (`addBatch(sql)` / `clearBatch()` /
`executeBatch()`).
Batch execution sends the recorded SQL statements to D1 as a single multi-statement
request, and MUST return the update count of each statement in an array in the order recorded
(a single multi-statement D1 request returns a result per statement; measured, PLAN.md §7).
A multi-statement D1 request is atomic (a failure partway rolls back earlier statements too),
so when any statement fails, no effect of any statement in the batch remains, and
`BatchUpdateException` MUST be thrown. D1 does not return the index of the failed statement,
so the update count array of the exception MUST NOT fabricate success or failure
for specific positions.
After batch execution and after clearing the batch, the recorded SQL
MUST be empty. Executing an empty batch returns an empty array and
MUST NOT send a
request.

#### Scenario: Executing multiple statements at once

- **WHEN** 3 INSERT statements are added with addBatch and executeBatch is called
- **THEN** one multi-statement request is sent and an update count array of length 3 is returned in statement order

#### Scenario: Failure of a statement partway

- **WHEN** executeBatch is called on a 3-statement batch whose second statement violates a constraint
- **THEN** `BatchUpdateException` is thrown and no effect of any statement, including the first, remains

#### Scenario: Empty batch

- **WHEN** executeBatch is called without adding SQL
- **THEN** an empty array is returned and no request is sent

### Requirement: Retrieving generated keys

When an update execution requested generated keys (`RETURN_GENERATED_KEYS`), the statement
MUST return the `meta.last_row_id` reported by D1 from the generated key API
(`getGeneratedKeys()`) as a result set of 1 row and 1 column (PLAN.md §5, point 7).
After an execution that did not request generated keys, or one where `last_row_id`
was not obtained, an empty result set MUST be returned. null
MUST NOT be
returned.

#### Scenario: Generated key after INSERT

- **WHEN** an INSERT is executed requesting generated keys while D1 returns `meta.last_row_id = 42`, and the generated keys are retrieved
- **THEN** a 1-row result set is returned with the value 42

#### Scenario: After execution without a request

- **WHEN** an update is executed without requesting generated keys and the generated keys are retrieved
- **THEN** an empty result set is returned

### Requirement: Static responses for PRAGMAs unsupported by D1

For PRAGMA statements issued by JetBrains IDE introspection that D1 does not accept
(`journal_mode` etc.), the statement MUST return a static result that is plausible for SQLite
instead of throwing (PLAN.md §5, point 2). PRAGMAs that get a static
response MUST NOT be sent to D1. PRAGMAs outside the static response set that
D1 accepts (`table_info` / `foreign_key_list` etc.) MUST be sent to D1
as ordinary statements.

D1 rejects `table_info`, `table_xinfo`, `index_list`, and `foreign_key_list` with `SQLITE_AUTH`
when the argument is one of its own `_cf_*` tables (for example `_cf_KV`). The IDE's SQLite
introspector reads `sqlite_master` itself and issues them for those tables, so these four
PRAGMAs on a table whose name starts with `_cf_` (case-insensitive, quoted or bare) MUST return
an empty result with the PRAGMA's usual columns and MUST NOT be sent to D1.

#### Scenario: Executing an unsupported PRAGMA

- **WHEN** `PRAGMA journal_mode`, which D1 does not accept, is executed as a query
- **THEN** a static 1-row result set is returned and no HTTP request is sent

#### Scenario: Table PRAGMA on a D1 internal table

- **WHEN** `PRAGMA table_info("_cf_KV")` is executed as a query
- **THEN** an empty result set with the `table_info` columns is returned and no HTTP request is sent

#### Scenario: Passing through a supported PRAGMA

- **WHEN** `PRAGMA table_info('users')` is executed as a query
- **THEN** the PRAGMA is sent to D1 and the result is returned as is

### Requirement: Statement execution settings

For execution settings (max rows, query timeout, fetch size, fetch direction, max field size,
statement pooling, escape processing, close on completion) and their queries, a statement
MUST NOT throw an unsupported-feature exception.

Settings that change results MUST actually take effect.

- **Max rows**: 0 means no limit. With a positive value, the number of rows in the returned result set
  MUST NOT exceed it. It must not be ignored on the grounds that D1 always returns all rows
- **Query timeout**: 0 means the default. A positive value MUST actually be used as the time limit,
  in seconds, for one request

Advisory settings that do not change results (fetch size, statement pooling) only need to be accepted
and reported when queried. Settings that differ from actual behavior (a fetch direction other than
forward, value truncation) MUST throw an exception instead of succeeding. Negative values MUST throw an exception.

A statement MUST report forward-only, read-only and close-at-commit as the type, concurrency
and cursor holdability of the result sets it creates.

#### Scenario: Max rows takes effect

- **WHEN** max rows is set to 2 and a query is executed while D1 returns 3 rows
- **THEN** at most 2 rows can be read

#### Scenario: Advisory settings

- **WHEN** the fetch size is set and then queried
- **THEN** the value that was set is returned and no exception is thrown

#### Scenario: Rejecting a setting that differs from reality

- **WHEN** setting a fetch direction other than forward is attempted
- **THEN** an exception is thrown

### Requirement: Result set cursor position queries

For queries about the current cursor position (current row number, whether before the first row,
after the last row, on the first row, on the last row) and the declarations of type, concurrency and
cursor holdability, a result set MUST NOT throw an unsupported-feature exception. JetBrains IDEs
call these while rendering the result grid.

The current row number is 1-based, and MUST be 0 before the first row and after the last.
For a result set with no rows, both "before first" and "after last"
MUST be false. A query on a closed result set
MUST throw an exception.

#### Scenario: Position changes while scanning

- **WHEN** the current row number and position checks are queried while advancing through a 3-row result set
- **THEN** before advancing it is 0 and "before first", after the first advance 1 and "first row", after the third advance 3 and "last row", and past the end 0 and "after last"

#### Scenario: Position of an empty result set

- **WHEN** position checks are queried on a result set with 0 rows
- **THEN** both "before first" and "after last" are false

### Requirement: Type reporting in result set metadata

Result set metadata MUST return, for each column, the JDBC type code, type name, value class name
and display size. D1 does not include declared column types in results, so these may be
inferred from the types of the values actually returned (integer -> integer type, real -> floating-point type,
boolean -> boolean type, strings and all-NULL columns -> string type).

Properties that cannot be determined from a result set (nullability, precision, scale, source table name)
MUST NOT be guessed, and the value JDBC defines as "unknown"
MUST be returned. Nullability as defined on the column is handled by the column listing of `jdbc-database-metadata`.

These properties MUST NOT throw an unsupported-feature exception. JetBrains IDEs call them for every
column each time they draw the result grid, so if even one throws, the result display itself stops.
An out-of-range column number MUST throw an exception.

#### Scenario: Type inference from values

- **WHEN** types are queried from the metadata of a result set with integer, real, string and boolean columns
- **THEN** the type codes of the integer, floating-point, string and boolean types are returned respectively, with the matching type names and class names

#### Scenario: All-NULL column

- **WHEN** the type of a column that is NULL in every row is queried
- **THEN** the string type is returned and no exception is thrown

#### Scenario: Properties that cannot be determined

- **WHEN** a column's nullability, precision and source table name are queried
- **THEN** the values representing "unknown" are returned respectively and no exception is thrown

#### Scenario: Out-of-range column number

- **WHEN** a type is queried with a nonexistent column number
- **THEN** an exception is thrown

### Requirement: Statement and result set warning chains

Warning queries (`getWarnings`) on statements and result sets MUST always return null while open
and MUST NOT throw an unsupported-feature exception
(JetBrains IDEs check warnings after execution; from the check on a real DataGrip in change B).
Clearing warnings (`clearWarnings`) MUST succeed as a no-op.

#### Scenario: Checking warnings after execution

- **WHEN** warnings of the statement and result set are queried after executing a query
- **THEN** both return null and no exception is thrown
