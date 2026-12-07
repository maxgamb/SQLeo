# Changes

## 2026.12.alpha1 — 2026-12-07

First community fork build from `legrandlegrand/SQLeo` commit `2addf95`.

- Replace the old custom MariaDB metadata source with unmodified MariaDB Connector/J 3.5.11.
- Add a MySQL/MariaDB metadata adapter for catalog/schema discovery, selected-database filtering and schema identities in table/key metadata.
- Fix empty database selectors and merged columns from same-named tables in different databases.
- Update the optional MySQL driver class and bundled MariaDB URL example.
- Modernize the Ant build for JDK 21, repair the test classpath, and retain pre-generated translation properties.
- Add 15 JDBC regression tests and correct one stale parser expected-format fixture.
- Add an isolated-profile Ubuntu launcher; preserve upstream license and attribution.
- Disable startup calls to the frozen upstream update/analytics endpoint.

Validated on MySQL 8.4.13 with MariaDB 3.5.11/2.7.15 and MySQL Connector/J 9.1.0. Also validated on an isolated MariaDB 11.4.14 server with the bundled driver in both catalog/schema modes, including a GUI test with same-named tables. A repeatable opt-in Docker integration target is included. This remains an alpha build; non-Ubuntu GUI validation is outstanding.
