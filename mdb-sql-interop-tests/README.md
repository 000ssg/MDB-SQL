# mdb-sql-interop-tests

![Java 25](https://img.shields.io/badge/Java-25-blue?logo=openjdk)
![Version 0.2.0-SNAPSHOT](https://img.shields.io/badge/version-0.2.0-SNAPSHOT-orange)
![License MIT](https://img.shields.io/badge/license-MIT-green)

PEX ↔ MDB ↔ MDB-SQL interoperability tests. No `Tests` badge: this module
is opt-in (see Build policy) and its count is not part of the normal-build
suite.

## What it verifies

Cells (JUnit `@Tag("interop-sql")`, in-process — no external services):

| Cell class | Coverage |
|------------|----------|
| `BridgeRoundTripInteropTest` | PEX parses → MDB-SQL routes → MDB stores → PEX result types: UPDATE/DELETE, JOIN, filtered COUNT |
| `MultiDialectInteropTest` | the same schema / DML / aggregates / JOIN executed through all four dialect engines (PostgreSQL, MySQL, Oracle, MSSQL) |
| `OlapInteropTest` | OLAP window functions, CTEs, and the mixed engine variant (OLTP + OLAP sharing one `FragmentStore`) |

The full pipeline smoke test (create/insert/select) stays in the normal
build as `mdb-sql-bridge`'s `InteroperabilityTest`.

The reference implementations are the sibling projects themselves
(`ssg:pex`, `ssg:mdb` at `0.2.0-SNAPSHOT`, mavenLocal first) — no Docker.
The interop matrix and the doc sync rule: [doc/COMPATIBILITY.md](../doc/COMPATIBILITY.md).

## Build policy

Opt-in only — a plain `./gradlew test` / `mvn test` never compiles or runs
this module. Execution commands and the CI gate (`run-interop` label):
[doc/ci-groups.md](../doc/ci-groups.md).

```bash
./gradlew :mdb-sql-interop-tests:test -PskipInteropTests=false
mvn verify -pl mdb-sql-interop-tests -am -DskipInteropTests=false
```
