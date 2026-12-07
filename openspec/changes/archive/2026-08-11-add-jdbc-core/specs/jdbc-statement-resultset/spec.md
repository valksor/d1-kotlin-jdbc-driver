## Purpose

Defines the external behavior of JDBC statement (Statement) execution and result sets (ResultSet) -
return values of the execution APIs, how the cursor advances, how columns are accessed, rules for
converting the JSON values returned by D1 into JDBC types, handling of NULL, and result set
metadata.

## ADDED Requirements

### Requirement: Query execution

A statement MUST send the SQL passed to the query execution API (`executeQuery`) to D1 and return
the returned rows as a forward-only result set. It MUST return a result set even when there are 0
rows, and MUST NOT return null.
When D1 returns an error, it MUST throw an exception instead of returning a result set (the kind of
exception follows `jdbc-error-mapping`).

#### Scenario: SELECT with rows

- **WHEN** `SELECT id, name FROM t` is executed as a query while D1 returns 2 rows
- **THEN** a result set from which the 2 rows can be read in order is returned

#### Scenario: SELECT with no rows

- **WHEN** a query is executed while D1 returns 0 rows
- **THEN** an empty result set is returned, and the first cursor advance returns false

### Requirement: Update statement execution

A statement MUST send the SQL passed to the update execution API (`executeUpdate`) to D1 and return
the number of changed rows returned by D1 (`meta.changes`). When D1 does not return the number of
changed rows, it MUST return 0.

#### Scenario: Executing an INSERT

- **WHEN** `INSERT INTO t VALUES (1)` is executed as an update while D1 returns `meta.changes = 1`
- **THEN** the return value is 1

#### Scenario: Statement that returns no changed row count

- **WHEN** DDL is executed as an update while D1 does not include the changed row count in `meta`
- **THEN** the return value is 0 and no exception is thrown

### Requirement: Generic execution and retrieving results

A statement MUST execute SQL with the generic execution API (`execute`), returning true when a
result set is obtained and false otherwise. When it returns true, the result set retrieval API MUST
return the result set and the update count retrieval API MUST return -1.
When it returns false, the result set retrieval API MUST return null and the update count retrieval
API MUST return the number of changed rows. D1 returns only one result per request, so a request to
move to the next result MUST always return false and close the current result set.

#### Scenario: Generic execution of a SELECT

- **WHEN** `SELECT 1` is executed generically
- **THEN** true is returned, the result set retrieval API returns a result set, and the update count retrieval API returns -1

#### Scenario: Generic execution of an UPDATE

- **WHEN** `UPDATE t SET a = 1` is executed generically while D1 returns `meta.changes = 3`
- **THEN** false is returned, the update count retrieval API returns 3, and the result set retrieval API returns null

#### Scenario: Moving to the next result

- **WHEN** moving to the next result is requested after a generic execution
- **THEN** false is returned, and the previous result set is in the closed state

### Requirement: Result set cursor

The cursor of a result set MUST advance forward only, and MUST be positioned before the first row
immediately after creation. An advance request MUST return true if there is a next row and false if
the end has been reached. Attempting to retrieve a column before the first row or after the last row
MUST throw an exception.

#### Scenario: Scanning all rows

- **WHEN** advancing is requested 3 times on a result set with 2 rows
- **THEN** the 1st and 2nd return true, and the 3rd returns false

#### Scenario: Column access before advancing

- **WHEN** retrieving a column is attempted without ever requesting an advance
- **THEN** an exception is thrown

### Requirement: Specifying columns

Columns of a result set MUST be specifiable by 1-based column number.
An out-of-range column number MUST throw an exception. Columns MUST also be specifiable by name, and
column name matching MUST NOT be case-sensitive. Specifying a nonexistent column name MUST throw an
exception containing that name. When several columns have the same name, the name MUST refer to the
column with the smallest column number. The column order MUST preserve the order in the row data
returned by D1.

#### Scenario: Access by column number

- **WHEN** column numbers 1 and 2 are retrieved from the result of `SELECT id, name FROM t`
- **THEN** the values of `id` and `name` are returned respectively

#### Scenario: Column name with different case

- **WHEN** a value is retrieved with `NAME` from a result with column name `name`
- **THEN** the value of the `name` column is returned

#### Scenario: Out-of-range column number

- **WHEN** column number 3 is retrieved from a result with 2 columns
- **THEN** an exception is thrown

#### Scenario: Nonexistent column name

- **WHEN** a value is retrieved with the nonexistent column name `missing`
- **THEN** an exception is thrown, and its message contains `missing`

### Requirement: Value type conversion

A result set MUST convert the JSON values returned by D1 into the requested JDBC type as follows.

- String retrieval: strings as is; integers, reals, and booleans as strings in their decimal or
  logical notation
- Integer retrieval (int / long): integers as their value, reals with the fractional part truncated,
  strings that can be interpreted as numbers as their value. An exception when the magnitude cannot
  be represented in the target type
- Real retrieval (double / float): integers and reals as their value, strings that can be
  interpreted as numbers as their value
- Boolean retrieval: for numbers, 0 is false and anything else is true. For strings, `true` / `1`
  are true, `false` / `0` / the empty string are false (case-insensitive), and anything else is an
  exception
- Generic retrieval (`getObject`): integers as Long, reals as Double, strings as String, booleans as
  Boolean, NULL as null

Attempting to retrieve as a number a string that cannot be interpreted as a number MUST throw an
exception. Retrieving a column whose value is a JSON array or object MUST throw an exception that
identifies it as unsupported
(support for BLOB and the like is out of scope for this change).

#### Scenario: Various retrievals of an integer value

- **WHEN** a column with value `42` is retrieved as an integer, a real, and a string
- **THEN** 42, 42.0, and `"42"` are returned respectively

#### Scenario: Integer retrieval of a real

- **WHEN** a column with value `3.9` is retrieved as an integer
- **THEN** 3 is returned

#### Scenario: Integer retrieval of a non-numeric string

- **WHEN** a column with value `"abc"` is retrieved as an integer
- **THEN** an exception is thrown

#### Scenario: Types of generic retrieval

- **WHEN** integer, real, string, and NULL columns are retrieved generically
- **THEN** Long, Double, String, and null are returned respectively

#### Scenario: Retrieving an array value

- **WHEN** a column whose value is a JSON array is retrieved
- **THEN** an exception identifying it as unsupported is thrown

### Requirement: Handling of NULL

When SQL NULL is retrieved, retrieval APIs that return objects MUST return null, and retrieval APIs
that return primitives MUST return zero values such as 0 / false. The API that asks whether the last
column retrieval was NULL MUST report the result correctly.
This result MUST be updated on every column retrieval.

#### Scenario: Retrieving a NULL column

- **WHEN** a NULL column is retrieved as a string and then the NULL check is queried
- **THEN** null is returned, and the NULL check returns true

#### Scenario: Updating the NULL check

- **WHEN** a non-NULL column is retrieved after a NULL column and the NULL check is queried
- **THEN** the NULL check returns false

### Requirement: Result set metadata

A result set MUST provide metadata that returns the column count and the name and label of each
column.
Column numbers are 1-based, and an out-of-range number MUST throw an exception.
Detailed reporting of column SQL types, precision, scale, and so on is out of scope for this change.

#### Scenario: Column count and names

- **WHEN** the metadata of the result of `SELECT id, name FROM t` is retrieved
- **THEN** the column count is 2, the name of column 1 is `id`, and the name of column 2 is `name`

### Requirement: Lifecycle of statements and result sets

Closing a statement MUST be idempotent, and when a statement is closed, the result set it had open
MUST also be closed. When a new execution is performed on a statement, the previous result set MUST
be closed. Execution on a closed statement and column access on a closed result set MUST throw an
exception.

#### Scenario: Closing the result set by closing the statement

- **WHEN** a statement is closed while its result set is open
- **THEN** that result set is in the closed state, and subsequent column access throws

#### Scenario: Replacing the result set by re-execution

- **WHEN** a query is executed twice in a row on the same statement
- **THEN** the first result set is in the closed state, and the second result set is usable

#### Scenario: Execution on a closed statement

- **WHEN** a query is executed on a closed statement
- **THEN** an exception is thrown
