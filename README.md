# SQLeo community fork

An independent continuation of [legrandlegrand/SQLeo](https://github.com/legrandlegrand/SQLeo), based on upstream commit `2addf95` and SQLeo 2019.01.rc1. This is not an official release by the original maintainer.

The first **2026.12.alpha1** build focuses on Ubuntu, Java 21, and current MySQL/MariaDB JDBC metadata. It is an experimental build, not a fully validated replacement for every database supported by SQLeo.

## What changed

- Bundles the unmodified **MariaDB Connector/J 3.5.11** instead of the legacy modified 1.4.6 metadata class.
- Handles MySQL/MariaDB databases exposed as JDBC catalogs or schemas, including drivers that return schemas while reporting schema support as false.
- Applies the database selected in SQLeo to tables, columns, keys, indexes and other metadata. Same-named tables in different databases retain separate column lists.
- Converts catalog identities in metadata results to the schema identities expected by SQLeo, including both ends of foreign keys.
- Uses `com.mysql.cj.jdbc.Driver` for the optional external MySQL Connector/J driver.
- Builds and tests with Java 21 and Ant; disables the frozen upstream startup update check.
- Keeps the GNU GPL license and upstream attribution. See [LICENSE.txt](LICENSE.txt) and [lib/THIRD-PARTY.txt](lib/THIRD-PARTY.txt).

SQL query result sets are not modified by the adapter. Only MySQL/MariaDB metadata is adapted; other database products keep their original JDBC metadata.

## Run on Ubuntu

Install a Java 21 runtime:

```sh
sudo apt update
sudo apt install openjdk-21-jre
```

Extract the binary archive, open a terminal in its folder, and run:

```sh
sh sqleo.sh
```

The launcher uses a separate `profile/` directory next to the application, so an existing SQLeo profile is not imported or overwritten. Do not copy credentials into this repository.

For a new connection choose **MariaDB / MySQL (MariaDB Connector/J)**. The bundled driver works with MySQL as well as MariaDB. Use a URL such as:

```text
jdbc:mariadb://localhost:3306/
```

Enter your own username/password and select the database in SQLeo. Replace `localhost` with the server address when the database runs on another computer. No `useCatalogTerm` parameter is required by this fork.

MySQL Connector/J is optional and is not included. If installed separately, use `com.mysql.cj.jdbc.Driver` with `jdbc:mysql://host:3306/`; `databaseTerm=SCHEMA` remains supported but is no longer required for metadata selection.

## Build and test

Requires a JDK (tested with Java 21) and Ant 1.10 with its JUnit task:

```sh
sudo apt install openjdk-21-jdk ant ant-optional
ant clean dist
```

Binary ZIP/TAR.GZ packages and a source ZIP are written to `dist/`. Dependencies needed by the build and JUnit are stored in the repository. No database or credentials are required by the automated tests.

The 15 new JDBC regression tests cover catalog and schema modes, selected-database filtering, same-named tables, primary/foreign keys, cross-database references, indexes, schema patterns, unsupported APIs, SQLState propagation, and SQLeo's own `ConnectionHandler`/`TableMetaData` integration. The existing parser test covers four SQL fixtures; its stale fourth expected-format fixture was updated without changing parser code.

## Optional disposable MariaDB integration test

With Docker and Python 3 available:

```sh
ant integration-test
```

This explicit opt-in target pulls the official MariaDB 11.4 image pinned by digest, starts a new container with a temporary in-memory data directory and a random port bound only to `127.0.0.1`, creates synthetic fixtures, then runs the bundled driver checks in catalog and schema modes. SQLeo connects using a generated account with only SELECT grants. The temporary server, data and generated credentials are removed on completion or test failure. No existing SQLeo profile or host database is used. Docker's downloaded image cache remains available for subsequent tests. Startup allows up to 60 seconds; Docker must be running.

## Validation and limits

Read-only integration tests on MySQL Server **8.4.13**, Java **21.0.13.1**:

| Driver | Database term | Outcome |
| --- | --- | --- |
| MariaDB 3.5.11 | Default catalog | Pass |
| MariaDB 3.5.11 | Explicit schema | Pass |
| MariaDB 2.7.15 (external test) | Default catalog | Pass |
| MySQL 9.1.0 (external test) | Default catalog | Pass |
| MySQL 9.1.0 (external test) | Explicit schema | Pass |

Each integration case checked 20 database entries and two same-named tables with 10 unique columns each, then executed SQLeo-generated `SELECT ... LIMIT 0` statements. No database rows or structures were changed. These local integration tests use private connection details and are not part of the repository or public test fixtures.

The bundled MariaDB driver was also verified against a disposable **MariaDB Server 11.4.14**, in both default catalog and explicit schema modes, using a SELECT-only account. These checks cover separate column lists, generated SELECT statements, primary keys, local and cross-database imported/exported keys, and indexes. A GUI test connected the application, selected each database, loaded two same-named tables with 3 and 4 fields, and successfully prepared/executed the generated seven-column `SELECT ... LIMIT 0`.

The MariaDB 3.5.11 driver's `getCrossReference()` returned no rows for the SELECT-only fixture account, as did the raw driver without SQLeo. The adapter preserves this visibility; imported/exported keys were verified separately. MySQL Connector/J validation above applies to the MySQL server; it is not the recommended driver for a MariaDB server.

Oracle, PostgreSQL and other database engines have not been integration-tested in this fork. Existing tests verify that other product metadata is passed through unchanged. The old Apple-specific `SQLeoMacApp` entry point remains in the source but is excluded from the portable build because it requires obsolete Apple APIs; use the standard `Application` entry point instead. Windows/macOS GUI behavior is not validated.

Metadata result sets in catalog mode are copied into disconnected rowsets to preserve schema identities consistently for both column names and numeric indexes. Very large metadata listings may use more memory than the native driver's streaming result sets.

The portable build starts with no connections or saved credentials. It does not configure database users, remote access or server permissions. Select read-only mode when inspecting a database if you do not intend to edit it; this fork retains SQLeo's existing database editing features.
