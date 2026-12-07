# jdbc-database-metadata Specification

## Purpose

Defines the external behavior of `DatabaseMetaData` that JetBrains IDE introspection needs: how the
driver and DBMS identify themselves, listing of tables, columns, primary keys and foreign keys,
exclusion of internal tables, and following schema changes.

## Requirements

### Requirement: Driver and DBMS self-identification

The metadata MUST return `Cloudflare D1 JDBC Driver for JetBrains IDEs`
as the driver name (the driver name carries the declaration that the backend is D1
and states the support scope; PLAN.md §1 and §5). The driver version MUST be
a non-empty string that matches the version of the distribution.

The database product name MUST be **`SQLite`**.
JetBrains IDEs choose the DML generation dialect of the data editor from the DBMS name
reported at runtime, not from the Dialect in the driver settings
(confirmed on a real DataGrip, 2026-08-12. With any name other than `SQLite`, a generic-dialect UPDATE
with a table alias without `AS` is generated, D1 rejects it with a syntax error,
and grid editing does not work). D1 is SQLite underneath, so this declaration
is accurate as a statement of SQL grammar compatibility.

The DBMS version MUST be a fixed value that is consistent with the SQLite features
measured as present or absent on D1
(D1 rejects `sqlite_version()` with `SQLITE_AUTH`, so the version cannot be
read at runtime. Measurements on 2026-08-12 showed features up to 3.45 (such as `jsonb`) available
and 3.48 features unavailable, so `3.45.1` is reported). It
MUST NOT be null or an empty string. The read-only query (`isReadOnly`)
MUST return false.

#### Scenario: Getting the driver name

- **WHEN** the metadata is obtained from a connection and the driver name is queried
- **THEN** `Cloudflare D1 JDBC Driver for JetBrains IDEs` is returned

#### Scenario: Getting the DBMS name

- **WHEN** the metadata is queried for the DBMS name and version
- **THEN** `SQLite` and the measurement-based fixed version are returned, and no request is sent for the query

### Requirement: Declaring the single schema main

Schema listing (`getSchemas`) MUST return exactly one schema, `main`, matching
the name of the main database in SQLite. Catalog listing
MUST return an empty result. The schema columns (`TABLE_SCHEM` etc.) of rows returned by
table, column and key listings MUST also be `main`.

If no namespace is declared at all, the JDBC host cannot create a node to hang tables from,
and the schema tree is empty (confirmed on a real DataGrip). Schema search pattern arguments
MUST be matched against `main`. However, null and the empty string may be treated as matching
(avoiding an empty tree takes priority over a strict JDBC reading).

#### Scenario: Listing schemas

- **WHEN** schemas are listed
- **THEN** only one row with `TABLE_SCHEM` equal to `main` is returned

#### Scenario: Schema column of table rows

- **WHEN** tables are listed
- **THEN** `TABLE_SCHEM` is `main` in every row

#### Scenario: Non-matching schema pattern

- **WHEN** tables are listed with schema pattern `other`
- **THEN** an empty result set is returned

### Requirement: Listing tables

Table listing (`getTables`) MUST return the user tables and views that exist in the
connected database, as a result set with the columns defined by JDBC (`TABLE_CAT` / `TABLE_SCHEM` /
`TABLE_NAME` / `TABLE_TYPE` etc.).
As JDBC defines, the table name pattern MUST be interpreted with `%` (any length)
and `_` (one character) as wildcards, and null MUST be treated
as matching everything.
When a type filter (`types`) is given,
only the matching kinds MUST be returned. Results MUST be returned
ordered by `TABLE_NAME`.

#### Scenario: Listing all tables

- **WHEN** tables `users` / `orders` and view `v_summary` exist and tables are listed with a null pattern and a null type filter
- **THEN** 3 entries are returned in table name order, with `TABLE_TYPE` of `TABLE` / `TABLE` / `VIEW` respectively

#### Scenario: Filtering by name pattern

- **WHEN** tables `users` / `orders` exist and the pattern `us%` is given
- **THEN** only `users` is returned

### Requirement: Excluding internal tables

Cloudflare D1 internal tables (those starting with `_cf_`) and SQLite internal tables
(those starting with `sqlite_`) MUST NOT appear in metadata listings,
including table listing (PLAN.md §5, point 3).

#### Scenario: Internal tables do not appear in listings

- **WHEN** the database contains `_cf_KV`, `sqlite_sequence` and the user table `users`, and everything is listed
- **THEN** only `users` is returned

### Requirement: Listing columns

Column listing (`getColumns`) MUST return, for each column of the target table, the column name,
type name, JDBC type code, nullability, default value and definition order (`ORDINAL_POSITION`, starting at 1)
in the column layout defined by JDBC. JDBC type codes MUST be mapped according to SQLite
type affinity
(INTEGER family -> integer type, REAL family -> floating-point type, TEXT family -> string type,
BLOB -> binary type, no type or other -> generic type).

#### Scenario: Getting column information

- **WHEN** columns are listed for the table `CREATE TABLE t (id INTEGER PRIMARY KEY, name TEXT NOT NULL, score REAL)`
- **THEN** 3 columns are returned in definition order, `name` is reported as not nullable, and each column's JDBC type code matches its affinity

### Requirement: Listing primary keys

Primary key listing (`getPrimaryKeys`) MUST return the primary key columns of the target table
in the column layout defined by JDBC (`COLUMN_NAME` / `KEY_SEQ` etc.).
A composite primary key has one row per column, and `KEY_SEQ` MUST express the order within the key.

#### Scenario: Composite primary key

- **WHEN** primary keys are listed for a table with a two-column composite primary key
- **THEN** 2 rows are returned, with `KEY_SEQ` 1 and 2 in key definition order

### Requirement: Listing foreign keys

Foreign key listing (`getImportedKeys` / `getCrossReference`) MUST return the foreign keys
referenced by the target table in the column layout defined by JDBC (referencing and referenced
table names and column names, `KEY_SEQ` etc.)
(PLAN.md §5, point 4). For a table without foreign keys, it MUST
return an empty result set. `getCrossReference` MUST return only the foreign keys that match
the specified parent and child table pair.

#### Scenario: Getting foreign keys

- **WHEN** `orders.user_id` references `users.id` and getImportedKeys is called for `orders`
- **THEN** one row is returned representing referencing `orders.user_id` and referenced `users.id`

#### Scenario: No foreign keys

- **WHEN** getImportedKeys is called for a table without foreign keys
- **THEN** an empty result set is returned

### Requirement: Safe handling of identifiers during metadata retrieval

When metadata listing embeds identifiers such as table names into SQL (PRAGMA etc.) internally,
they MUST be properly quoted as identifiers (PLAN.md §5, point 6).
Even when given a table name containing quotes or symbols, the SQL MUST NOT be
assembled in a way that lets it be interpreted as different SQL.

#### Scenario: Table name containing symbols

- **WHEN** columns are listed for a table name containing a quote, such as `weird"name`
- **THEN** it is treated as a query for the table with that name, and the SQL structure is not broken and no other statement is executed

### Requirement: Following schema changes

Metadata listing after DDL (CREATE / ALTER / DROP) executed on the same connection
MUST reflect the changed schema (even if column information etc. is cached internally,
stale results must not be returned after DDL;
PLAN.md §5, point 5).

#### Scenario: Listing after DDL

- **WHEN** columns are listed, `ALTER TABLE t ADD COLUMN extra TEXT` is executed on the same connection, and columns are listed again
- **THEN** the second listing includes the `extra` column

### Requirement: Unsupported listings that do not block introspection

Listing methods that a JetBrains IDE may call during introspection and that this driver
does not support (procedures, UDTs and others whose concept does not exist in D1)
may return an empty result set instead of throwing. When returning empty, the result set
MUST have the column layout defined by JDBC.

#### Scenario: Listing procedures

- **WHEN** procedure listing (`getProcedures`) is called
- **THEN** no exception is thrown and an empty result set is returned
