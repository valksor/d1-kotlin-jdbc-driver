# jdbc-driver-connection delta

## MODIFIED Requirements

### Requirement: Handling of transaction control

The D1 HTTP query API does not provide transactions spanning multiple requests, so actual execution
is always auto-commit, and each statement takes effect when it is sent.

On the other hand, grid editing (Submit) in JetBrains IDEs unconditionally uses the call sequence
"disable auto-commit → DML → commit", regardless of the transaction mode setting (Tx: Auto) or the
number of changes (even a 1-cell change) (confirmed on a real DataGrip, 2026-08-12. No IDE setting
avoids this). Rejecting the disable request would make grid editing itself unusable, so a connection
must behave as follows.

- A request to disable auto-commit (`setAutoCommit(false)`) MUST be accepted and succeed. After
  accepting it, the execution behavior in which each statement is committed when sent MUST NOT change
- A query of the auto-commit setting MUST return the value last set
- A commit request while disabled MUST succeed as a no-op
  (each statement is already committed at execution time, so the report "everything is committed" is
  always true). A commit request during auto-commit MUST throw an exception (the JDBC contract)
- Rollback requests are handled according to "whether it would be a lie". In a section where no
  statement that may write has been executed since disabling, there is nothing to undo and "nothing
  is undone" is true, so it MUST succeed as a no-op
  (grid Submit unconditionally calls a defensive rollback right after starting a transaction, so
  throwing here would make Submit itself impossible). A rollback after executing a statement that
  may write MUST NOT pretend to succeed, and MUST throw an exception that makes clear that the
  effects of the executed statements are not undone. This is the line that upholds the principle of
  "not pretending to be able to undo"; succeeding as a no-op would mislead the host and the user into
  thinking "the changes were undone". A section is closed by a commit or a change of the auto-commit
  setting, and the record MUST be reset

#### Scenario: Same call sequence as grid Submit

- **WHEN** calling `setAutoCommit(false)` → `rollback()` (defensive cleanup) → execution of a write statement → `commit()` → `setAutoCommit(true)` in order
- **THEN** all succeed, and the write statement is sent to D1 at execution time without waiting for commit

#### Scenario: Querying auto-commit

- **WHEN** the auto-commit setting is queried right after connecting, and after `setAutoCommit(false)`
- **THEN** true and false are returned respectively

#### Scenario: Disabling auto-commit

- **WHEN** auto-commit is set to false and a write statement is executed
- **THEN** the setting succeeds, and the write statement is sent to D1 at execution time without waiting for commit

#### Scenario: Explicit commit

- **WHEN** a commit is requested while auto-commit is disabled / a commit is requested while still in auto-commit
- **THEN** the former succeeds as a no-op without sending a request, and the latter throws an exception

#### Scenario: Rollback with nothing to undo

- **WHEN** auto-commit is disabled and a rollback is requested without executing a write (or after executing only reads)
- **THEN** it succeeds as a no-op and no request is sent

#### Scenario: Rejecting rollback

- **WHEN** a rollback is requested after executing a write statement while auto-commit is disabled
- **THEN** an exception is thrown, and its message makes clear that the effects of the executed statement remain

#### Scenario: Closing the section by commit

- **WHEN** a write statement is executed while disabled, committed, and then a rollback is requested
- **THEN** the rollback succeeds as a no-op

## ADDED Requirements

### Requirement: Connection warnings chain

The connection warnings query (`getWarnings`) MUST always return null while the connection is open,
and MUST NOT throw an unsupported exception.
Clearing warnings (`clearWarnings`) MUST succeed as a no-op.
A warnings query on a closed connection MUST throw an exception (the JDBC contract).

JetBrains IDEs call `getWarnings` during Test Connection, and with
`SQLFeatureNotSupportedException` (`0A000`) the connection check itself fails (verification on a real
DataGrip in change B, 2026-08-12. The implementation was fixed in change B, and this requirement
specifies that behavior).

#### Scenario: Checking warnings on an open connection

- **WHEN** warnings are queried right after connecting
- **THEN** null is returned and no exception is thrown

#### Scenario: Checking warnings on a closed connection

- **WHEN** warnings are queried after the connection is closed
- **THEN** an exception is thrown

### Requirement: Retrieving metadata from a connection

Retrieving metadata from a connection (`getMetaData`) MUST return a functioning `DatabaseMetaData`
and MUST NOT throw an unsupported exception.
The behavior of the returned metadata follows `jdbc-database-metadata`. Retrieving metadata from a
closed connection MUST throw an exception.

#### Scenario: Retrieving metadata

- **WHEN** metadata is obtained from an open connection and the driver name is queried
- **THEN** no unsupported exception is thrown, and the driver name defined by `jdbc-database-metadata` is returned

### Requirement: Connection setting and state queries

For the queries that JDBC hosts call to examine the properties of a connection (catalog name, schema
name, transaction isolation level, cursor holdability, client info, type map, network timeout,
native SQL conversion, unwrapping), a connection MUST NOT throw unsupported exceptions. JetBrains
IDEs call these right after connecting and every time results are displayed, so if even one throws,
the operation stops there.

For items whose concept D1 does not have, the following values that represent reality MUST be
returned.

- Catalog name: null (ignore set requests and succeed)
- Schema name: `main` (consistent with the single schema report of `jdbc-database-metadata`.
  Ignore set requests and succeed)
- Transaction isolation level: "no transaction"
- Cursor holdability: "close cursors at commit"
- Client info and type map: empty

A request to set the transaction isolation level MUST be accepted as a no-op if it is a JDBC
standard level (because grid Submit in JetBrains IDEs sets it when starting a transaction. D1
executes each request atomically and serially, so whatever level is requested, the actual behavior
is never weaker, and JDBC also permits substituting levels).
After accepting it, the query MUST still return the reality, "no transaction".
A non-standard value MUST throw an exception.

On the other hand, a setting that pretends to a state different from actual behavior (such as holding
cursors over commit) MUST NOT succeed and MUST throw an exception. Native SQL conversion MUST return
the input unchanged, because JDBC escape syntax is not interpreted.

#### Scenario: Querying concepts that do not exist

- **WHEN** the catalog name, schema name, and client info are queried
- **THEN** null, `main`, and empty are returned respectively, and no exception is thrown

#### Scenario: Accepting an isolation level setting

- **WHEN** a standard isolation level (READ_COMMITTED, etc.) is set and then queried
- **THEN** the setting succeeds, and the query returns "no transaction"

#### Scenario: Rejecting a setting that differs from reality

- **WHEN** setting cursor holdability over commit is attempted
- **THEN** an exception is thrown and the setting does not change

#### Scenario: Ignoring the catalog setting

- **WHEN** the catalog name is set and then queried
- **THEN** no exception is thrown, and the query result remains null

### Requirement: Creating statements with a specified result set type

A connection MUST provide the statement creation APIs that specify result set type, concurrency, and
cursor holdability. The only result sets this driver can create are "forward-only, read-only,
closed at commit", and specifications matching that MUST be accepted.

Specifications that do not match (scrollable, updatable, held over commit) MUST NOT be silently
downgraded, and MUST throw an exception.
This is because pretending to be an updatable result set would silently lose edits that the host
makes through the result set.

#### Scenario: Specifying a type that can be created

- **WHEN** a statement is created specifying forward-only and read-only
- **THEN** a statement is returned and no exception is thrown

#### Scenario: Specifying a type that cannot be created

- **WHEN** a statement is created specifying an updatable result set
- **THEN** an exception is thrown

### Requirement: Creating prepared statements

A connection MUST be able to create a prepared statement from SQL with placeholders
(behavior follows `jdbc-prepared-statement`). Creation with a generated key return specification
(`RETURN_GENERATED_KEYS` / `NO_GENERATED_KEYS`) MUST also be accepted. Creation from a closed
connection MUST throw an exception.

#### Scenario: Creating a prepared statement

- **WHEN** `prepareStatement("SELECT * FROM t WHERE id = ?")` is called on an open connection
- **THEN** a prepared statement is returned and no exception is thrown

#### Scenario: Creation from a closed connection

- **WHEN** creating a prepared statement on a closed connection is attempted
- **THEN** an exception is thrown
