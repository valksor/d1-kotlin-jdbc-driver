# d1-kotlin-jdbc-driver

A JDBC driver written in Kotlin, for using Cloudflare D1 from the Database Tools of
JetBrains IDEs.

The driver turns the D1 HTTP API into the JDBC interface. Its only runtime dependency
is kotlin-stdlib, and it ships as a single shaded JAR with relocated packages.

## Supported scope

**Only the Database Tools of JetBrains IDEs (DataGrip, IntelliJ IDEA Ultimate, and so
on) are supported.** The driver is not guaranteed to work with other JDBC hosts, such
as applications that embed it. The driver itself declares this scope by returning
`Cloudflare D1 JDBC Driver for JetBrains IDEs` from `DatabaseMetaData.getDriverName()`.

Cloudflare Workers cannot run Java, so using this driver from Workers is not a goal.

## How to use

### 1. Get the JAR

Download `d1-kotlin-jdbc-driver-<version>-all.jar` from the
[Releases](https://github.com/valksor/d1-kotlin-jdbc-driver/releases) page: the latest versioned
release, or the [`nightly`](https://github.com/valksor/d1-kotlin-jdbc-driver/releases/tag/nightly)
prerelease for a build of the current master.

To build it yourself:

```bash
./gradlew shadowJar
```

This creates `build/libs/d1-kotlin-jdbc-driver-<version>-all.jar`.

To update to a newer version, download the new JAR and replace the old one in
**Driver Files** in DataGrip (your registered data sources keep working).

### 2. Register the driver in DataGrip

1. Open **File → Data Sources and Drivers → Drivers** and press `+` to create a new driver
2. Add the JAR above to **Driver Files** (the JAR is registered via `META-INF/services`,
   so the Driver class `dev.thinkami.d1jdbc.D1Driver` is detected automatically)
3. Add `jdbc:cloudflare:d1://{database}` to **URL templates**

> **Why the DBMS shows up as "SQLITE"**: this driver reports `SQLite` as its DBMS name.
> JetBrains IDEs use this name, reported at run time, to choose the SQL dialect for the
> data editor (the Dialect option in the driver settings only affects completion and
> highlighting; it does not change the SQL the IDE generates). If the name were not
> SQLite, submitting grid edits would generate SQL that is not valid SQLite, and D1
> would reject it. Because D1 really is SQLite inside, reporting SQLite is a true
> statement about SQL compatibility. You can still tell the connection is D1 by the
> driver name, `Cloudflare D1 JDBC Driver for JetBrains IDEs`. The DBMS version is a
> fixed value that does not contradict the SQLite features we measured on real D1
> (D1 refuses to run `sqlite_version()`, so the version cannot be read at run time).
> Also, the gray "UNKNOWN" label next to Test Connection is a fixed label that DataGrip
> puts on custom drivers. The driver cannot change it, and it does no harm (the dialect
> is chosen correctly through the runtime report described above).

### 3. Create a data source

| Field | Value |
| --- | --- |
| URL | `jdbc:cloudflare:d1://<database_id>` (the database_id is a UUID) |
| User | your Cloudflare account_id |
| Password | a Cloudflare API token (with the D1 Edit permission) |

**There is no way to write the API token into the URL.** Always pass the token in the
Password field (or in the `apiToken` property when using the driver from code).

The driver accepts only the connection properties below. Unknown keys cause an error,
so that typos do not go unnoticed.

| Key | Meaning |
| --- | --- |
| `user` / `accountId` | account_id (if you set both, use the same value) |
| `password` / `apiToken` | API token (same rule as above) |
| `baseUrl` | base URL to connect to (default: `https://api.cloudflare.com`). For tests |

## What works and what does not

Works:

- Queries and updates through `Statement` / `PreparedStatement` (parameters are sent
  as D1 `params`)
- Listing tables, views, columns, primary keys, and foreign keys through
  `DatabaseMetaData` (D1's internal `_cf_*` tables and SQLite's `sqlite_*` tables do
  not appear in the schema tree)
- Generated keys (`meta.last_row_id`) through `Statement.RETURN_GENERATED_KEYS`
- Batch execution (see the note below)

Does not work:

- **Undoing changes with a transaction (rollback).** The D1 HTTP API has no
  interactive transactions, so every statement becomes final the moment it runs.
  `setAutoCommit(false)` and `commit()` are accepted for compatibility (the Submit of
  DataGrip's grid editing always calls them), but they do not create atomicity.
  **`rollback()` succeeds only when there is nothing to undo. After a write it fails,
  to tell you that the statements already executed kept their effects.** If a grid
  edit Submit fails halfway, the changes that already succeeded are not undone
- Dedicated accessors for BLOB / date-time types, and index listing (`getIndexInfo`
  returns an empty result)
- Reading the DBMS version at run time. D1 refuses `sqlite_version()`, so the driver
  reports a fixed value based on measurements (see above)

### Watch out: batch atomicity

The two kinds of batches differ in atomicity. This split cannot be avoided, because
the D1 API does not accept multiple statements together with parameters.

| | Sent as | Atomic? | If it fails halfway |
| --- | --- | --- | --- |
| `Statement.executeBatch()` | all statements in one request | **atomic** | no statement keeps its effect |
| `PreparedStatement.executeBatch()` | one request per item | **not atomic** | items that already succeeded stay |

When a `PreparedStatement` batch fails halfway, `BatchUpdateException.getUpdateCounts()`
contains the number of items that succeeded up to that point. For a `Statement` batch
this array is always empty, because D1 does not report which statement failed, and the
whole batch is rolled back anyway.

## Development

```bash
./gradlew test        # unit tests + property-based tests (no network needed)
./gradlew shadowJar   # distribution JAR + relocation / service registration checks
./gradlew seedD1      # load seed data into real D1 for visual checks
```

Integration tests run only in an environment where `CLOUDFLARE_ACCOUNT_ID` /
`CLOUDFLARE_API_TOKEN` / `CLOUDFLARE_D1_DATABASE_ID` are all set. CI does not set
them, so integration tests are skipped there automatically.

See [PLAN.md](PLAN.md) for the overall design (in Japanese).

### How a development session starts and ends

All development happens inside the devcontainer (for the one-time host-side setup,
see [docs/host-setup.md](docs/host-setup.md), in Japanese).

1. **Connect**: start the container with "Reopen in Container" in VS Code. From a
   terminal, enter the container over SSH (`ssh devcontainer-d1-kotlin-jdbc`; the SSH
   setup is in the "SSH Connection" section of [docs/host-setup.md](docs/host-setup.md))
2. **Work**: follow the spec-driven OpenSpec flow (the `/opsx:*` commands; the rules
   are in [CLAUDE.md](CLAUDE.md) and [PLAN.md](PLAN.md)). Commits made inside the
   container stay **unsigned**
3. **Push**: pushing from the container is impossible by design. On the host (mac),
   run `/resign-commits` (or `resign-commits.sh`) to review the unsigned commits and
   re-sign them all at once, then run `git push` on the host. **Re-signing changes the
   commit hashes, so always do it before pushing**

### How releases work

Every push to master runs the tests, builds the shaded JAR, and replaces the `nightly`
prerelease with it (one moving `nightly` tag; no tag per push).

To make a versioned release, raise `version` in `build.gradle.kts` and push to master.
release.yml then also creates (or, on later pushes, recreates) a **draft release** `v<version>`
with the JAR attached. No draft is made once a release for that version is published. If the tag
already exists without a published release (for example a tag copied into a fork), the draft is
built from the tag's own commit. Check the draft and publish it in the GitHub UI; this creates the
tag when it does not exist yet. The workflow never changes a published release. If one turns out to be
broken, raise the version and make a new release (a draft can always be thrown away before it is
published). Immutable releases must stay off in this repository, because they would block
replacing the nightly.

## License

MIT License. See [LICENSE](LICENSE) for details.

## Acknowledgements

This project learned a lot from the two earlier D1 JDBC driver implementations —
about expected behavior such as retry conditions, static answers for PRAGMAs that D1
does not support, hiding internal tables, and mapping the `meta` fields to the JDBC
API:

- [afkfish/d1-jdbc-driver](https://github.com/afkfish/d1-jdbc-driver)
- [isaac-mcfadyen/d1-jdbc-driver](https://github.com/isaac-mcfadyen/d1-jdbc-driver)

This repository is a new implementation. **No code, comments, or identifier names
were copied from them** (this is an unconditional policy, regardless of their
licenses). Only design ideas and behavior specifications were taken in.


## Related Blog (Written in Japanese)

- [Building a Kotlin JDBC driver for JetBrains IDEs that reads and writes Cloudflare D1](https://thinkami.hatenablog.com/entry/2026/08/15/233350)