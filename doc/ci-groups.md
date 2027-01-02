# CI Parallel Test Groups

## Build policy

`mdb-sql-interop-tests` is **NOT part of the normal build**. A plain
`./gradlew test` / `mvn test` never compiles or runs it. It is opt-in only:

```bash
./gradlew :mdb-sql-interop-tests:test -PskipInteropTests=false [-Pinterop.group=interop-sql]   # Gradle
mvn verify -pl mdb-sql-interop-tests -am -DskipInteropTests=false [-Dinterop.group=interop-sql]  # Maven
```

On CI, interop tests run **only in the dedicated `interoperability-tests`
job** (`.github/workflows/ci.yml`), enabled by the `run-interop` PR label.
The job installs the sibling reference artifacts (MDB, PEX, lego-flow)
first; the group itself needs no external services. Locally the group can
be run any time the sibling artifacts are in the local Maven repository
(`./gradlew publishToMavenLocal` in each sibling, or the GitHub Packages
fallback).

## Groups

Each group is a JUnit `@Tag`. Gradle maps `-Pinterop.group=<group>` onto a
JUnit tag filter; Maven maps `-Dinterop.group=<group>` onto the surefire
`<groups>` filter.

| Group | CI job | Reference services | Tests |
|-------|--------|--------------------|-------|
| `interop-sql` | `interoperability-tests` | none (in-process) | PEX ↔ MDB ↔ MDB-SQL pipeline against the installed sibling artifacts: bridge round-trips, per-dialect SQL (all four dialects), OLAP/mixed engine variants |

## Execution commands

```bash
# All interop cells
./gradlew :mdb-sql-interop-tests:test -PskipInteropTests=false

# A single group
./gradlew :mdb-sql-interop-tests:test -PskipInteropTests=false -Pinterop.group=interop-sql
```

## Tag conventions

- **Group tags are exact** — `-Pinterop.group=<g>` maps to the JUnit tag
  filter, so a typo in the group name runs nothing. The Maven pom carries
  the `interop.failIfNoTests` flag (default `false`) for a requested group
  that matches no tests.
- **Cell classes are tagged** — every cell class in the module carries
  `@Tag("interop-sql")`; new cells join an existing group by tag, no build
  file changes needed.

## Doc sync rule

Adding or removing a group or cell updates this file,
[COMPATIBILITY.md](COMPATIBILITY.md), and `mdb-sql-interop-tests/doc/REQUIREMENTS.md`
in the same commit (see [doc/COMPATIBILITY.md](COMPATIBILITY.md) for the
full rule).
