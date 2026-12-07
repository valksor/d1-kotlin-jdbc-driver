# jdbc-database-metadata delta

## Purpose

Defines the external behavior of `DatabaseMetaData` that JetBrains IDE introspection needs -
self-reporting of the driver / DBMS, enumeration of tables, columns, primary keys, and foreign keys,
exclusion of internal tables, and following schema changes.

## ADDED Requirements

### Requirement: Driver and DBMS self-reporting

The metadata MUST return `Cloudflare D1 JDBC Driver for JetBrains IDEs` as the driver name
(the driver name carries the self-report that the backend is really D1 and what the supported scope
is. PLAN.md §1 and §5). The driver version MUST be a non-empty string that matches the version of
the distributable.

The DBMS name (database product name) MUST be **`SQLite`**.
This is because JetBrains IDEs decide the DML generation dialect of the data editor from the DBMS
name reported at runtime, not from the Dialect in the driver settings (confirmed on a real DataGrip,
2026-08-12. With anything other than `SQLite`, the generic dialect generates an UPDATE with a table
alias without `AS`, which D1 rejects as a syntax error, so grid editing does not work). The backend
of D1 is SQLite, and this report matches reality as a declaration of SQL grammar compatibility.

The DBMS version MUST be a fixed value that is consistent with the availability of SQLite features
measured on D1 (D1 rejects `sqlite_version()` with `SQLITE_AUTH`, so it cannot be obtained at
runtime. In the measurement of 2026-08-12, features up to 3.45 (`jsonb`, etc.) are available and
features of 3.48 are not → report `3.45.1`). It MUST NOT return null or the empty string. The
read-only query (`isReadOnly`) MUST return false.

#### Scenario: Retrieving the driver name

- **WHEN** metadata is obtained from a connection and the driver name is queried
- **THEN** `Cloudflare D1 JDBC Driver for JetBrains IDEs` is returned

#### Scenario: Retrieving the DBMS name

- **WHEN** the metadata is queried for the DBMS name and version
- **THEN** `SQLite` and the measurement-based fixed version are returned, and no request is sent for the query

### Requirement: Reporting the single schema main

Schema enumeration (`getSchemas`) in the metadata MUST return exactly 1 schema, `main`, matching the
name of SQLite's main database. Catalog enumeration MUST return empty. The schema columns
(`TABLE_SCHEM`, etc.) of the rows returned by table, column, and key enumeration MUST also be
`main`.

If no namespace at all is reported, the JDBC host cannot create a node to hang tables under, and the
schema tree becomes empty (confirmed on a real DataGrip). Schema search pattern arguments MUST be
matched against `main`. However, null and the empty string may be treated as a match (avoiding the
accident of an empty tree takes priority over strict JDBC interpretation).

#### Scenario: Enumerating schemas

- **WHEN** schemas are enumerated
- **THEN** only 1 row whose `TABLE_SCHEM` is `main` is returned

#### Scenario: Schema column of table rows

- **WHEN** tables are enumerated
- **THEN** `TABLE_SCHEM` of every row is `main`

#### Scenario: Non-matching schema pattern

- **WHEN** tables are enumerated with schema pattern `other`
- **THEN** an empty result set is returned

### Requirement: Table enumeration

Table enumeration (`getTables`) in the metadata MUST return the user tables and views that exist in
the connected database as a result set with the column layout prescribed by JDBC (`TABLE_CAT` /
`TABLE_SCHEM` / `TABLE_NAME` / `TABLE_TYPE`, etc.).
The table name pattern MUST be interpreted with `%` (any length) and `_` (1 character) as wildcards,
as JDBC prescribes, and null MUST be treated as matching everything. When a type filter (`types`) is
given, only the matching kinds MUST be returned. Results MUST be returned in `TABLE_NAME` order.

#### Scenario: Enumerating all tables

- **WHEN** enumeration runs with pattern null and type filter null while tables `users` / `orders` and view `v_summary` exist
- **THEN** 3 entries are returned in table name order, with `TABLE_TYPE` being `TABLE` / `TABLE` / `VIEW` respectively

#### Scenario: Filtering by name pattern

- **WHEN** pattern `us%` is given while tables `users` / `orders` exist
- **THEN** only `users` is returned

### Requirement: Excluding internal tables

Internal tables of Cloudflare D1 (those starting with `_cf_`) and internal tables of SQLite (those
starting with `sqlite_`) MUST NOT appear in metadata enumeration, including table enumeration
(point 3 of PLAN.md §5).

#### Scenario: Internal tables do not appear in enumeration

- **WHEN** everything is enumerated while the database has `_cf_KV`, `sqlite_sequence`, and the user table `users`
- **THEN** only `users` is returned

### Requirement: Column enumeration

Column enumeration (`getColumns`) in the metadata MUST return, for each column of the target table,
the column name, type name, JDBC type code, nullability, default value, and definition order
(`ORDINAL_POSITION`, 1-based) in the column layout prescribed by JDBC. The JDBC type code MUST be
mapped based on SQLite type affinity
(INTEGER affinity → integer type, REAL affinity → floating point type, TEXT affinity → string type,
BLOB → binary type, no type or other → generic type).

#### Scenario: Retrieving column information

- **WHEN** columns are enumerated for the table of `CREATE TABLE t (id INTEGER PRIMARY KEY, name TEXT NOT NULL, score REAL)`
- **THEN** 3 columns are returned in definition order, the nullability of `name` is "not nullable", and the JDBC type code of each column is the value corresponding to its affinity

### Requirement: Primary key enumeration

Primary key enumeration (`getPrimaryKeys`) in the metadata MUST return the primary key columns of
the target table in the column layout prescribed by JDBC (`COLUMN_NAME` / `KEY_SEQ`, etc.).
A composite primary key MUST have 1 row per column, with `KEY_SEQ` expressing the order within the
key.

#### Scenario: Composite primary key

- **WHEN** primary keys are enumerated for a table with a 2-column composite primary key
- **THEN** 2 rows are returned, with `KEY_SEQ` being 1 and 2 in key definition order

### Requirement: Foreign key enumeration

Foreign key enumeration (`getImportedKeys` / `getCrossReference`) in the metadata MUST return the
foreign keys that the target table references in the column layout prescribed by JDBC (table names
and column names of the referencing and referenced sides, `KEY_SEQ`, etc.)
(point 4 of PLAN.md §5). For a table without foreign keys, an empty result set MUST be returned.
`getCrossReference` MUST return only the foreign keys matching the specified parent/child table
pair.

#### Scenario: Retrieving a foreign key

- **WHEN** getImportedKeys is called for `orders` while `orders.user_id` references `users.id`
- **THEN** 1 row is returned representing referencing `orders.user_id` and referenced `users.id`

#### Scenario: No foreign keys

- **WHEN** getImportedKeys is called on a table without foreign keys
- **THEN** an empty result set is returned

### Requirement: Safe handling of identifiers during metadata retrieval

When metadata enumeration internally embeds identifiers such as table names into SQL (PRAGMA, etc.),
they MUST be properly quoted as identifiers (point 6 of PLAN.md §5).
Even when given a table name containing quotes or symbols, the SQL MUST NOT be assembled in a way
that could be interpreted as different SQL.

#### Scenario: Table name containing symbols

- **WHEN** columns are enumerated with a table name containing a quote, such as `weird"name`
- **THEN** it is treated as a query for the table with that name, and the SQL structure is not broken and no other statement is executed

### Requirement: Following schema changes

Metadata enumeration after executing DDL (CREATE / ALTER / DROP) on the same connection MUST reflect
the changed schema (even when column information etc. is cached internally, stale results must not
be returned after DDL execution. Point 5 of PLAN.md §5).

#### Scenario: Enumeration after DDL

- **WHEN** columns are enumerated, then `ALTER TABLE t ADD COLUMN extra TEXT` is executed on the same connection, and columns are enumerated again
- **THEN** the second enumeration includes the `extra` column

### Requirement: Unsupported enumerations that do not block introspection

Enumeration methods that this driver does not support but that JetBrains IDEs may call during
introspection (procedures, UDTs, and others whose concept does not exist in D1) may return an empty
result set instead of throwing. When returning empty, the result set MUST have the column layout
prescribed by JDBC.

#### Scenario: Enumerating procedures

- **WHEN** procedure enumeration (`getProcedures`) is called
- **THEN** no exception is thrown and an empty result set is returned
