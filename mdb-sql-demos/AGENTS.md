# mdb-sql-demos — Module Notes

> **Project-wide conventions**: See [root AGENTS.md](../AGENTS.md) for requirements documentation, architecture practices, git commit rules, coding conventions, testing discipline, and the verification protocol.
>
> This file covers module-specific details not covered by the root guide.

## Module Purpose

Usage examples and scenario demonstrations (`DemoRunner`). Reference material
— not a library, not published.

## Module Invariants

- **Both reactors, not published** — in the Maven and Gradle reactors;
  excluded from publishing (`nonPublishedProjects` in root `build.gradle.kts`).
- **No tests** — demos are run, not verified: `./gradlew :mdb-sql-demos:runDemos`
  (or `runAllDemos`) executes the `DemoRunner` scenario set.
- **Demos must compile against the current bridge API** — they double as
  living API documentation; keep them in sync when the public API changes.
