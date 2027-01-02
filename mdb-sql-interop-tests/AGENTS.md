# mdb-sql-interop-tests — Module Notes

> **Project-wide conventions**: See [root AGENTS.md](../AGENTS.md) for requirements documentation, architecture practices, git commit rules, coding conventions, testing discipline, and the verification protocol.
>
> This file covers module-specific details not covered by the root guide.

## Module Purpose

Opt-in interoperability cells for the PEX ↔ MDB ↔ MDB-SQL pipeline
(in-process, no external services): bridge round-trips, per-dialect SQL
through all four dialect engines, and the OLAP/mixed engine variants. The
full interop matrix and the doc sync rule: [doc/COMPATIBILITY.md](../doc/COMPATIBILITY.md).

## Module Invariants

- **NOT part of the normal build** — `compileTestJava` + `Test` are enabled
  only with `-PskipInteropTests=false` (Gradle) / `-DskipInteropTests=false`
  (Maven, surefire `skipInteropTests=true` by default). A plain
  `./gradlew test` / `mvn test` must never compile or run this module.
- **Dependency mirror** — the Gradle dependency list is a mirror of
  `pom.xml`; adding a cell that exercises a new artifact updates BOTH files
  in the same commit (dual-reactor consistency).
- **Test-only, not published** — no `src/main`, `Jar` disabled (Gradle),
  install/deploy skipped (Maven), in `nonPublishedProjects` (root
  `build.gradle.kts`).
- **Groups are JUnit tags** — every cell class carries `@Tag("interop-sql")`;
  `-Pinterop.group=<g>` / `-Dinterop.group=<g>` filter on the tag. Tag
  conventions and execution commands: [doc/ci-groups.md](../doc/ci-groups.md).
- **Reference implementations are the siblings** — `ssg:pex` / `ssg:mdb`
  at `0.2.0-SNAPSHOT` (mavenLocal first, GitHub Packages fallback). No
  Docker, no external services.
- **In-build smoke cell** — one smoke test (the full pipeline
  create/insert/select) deliberately stays in `mdb-sql-bridge`'s
  `InteroperabilityTest` so the normal build always checks the contract;
  keep exactly one smoke test there, the rest lives here.

## Doc Sync Rule

Adding or removing a cell (class or method) requires, in the same commit:
`doc/COMPATIBILITY.md` (matrix row), `doc/ci-groups.md` (group table, if the
group's test set changes), and the module `doc/REQUIREMENTS.md` entry.
