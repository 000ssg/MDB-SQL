# mdb-sql-integration

![Java 25](https://img.shields.io/badge/Java-25-blue?logo=openjdk)
![Version 0.2.0-SNAPSHOT](https://img.shields.io/badge/version-0.2.0-SNAPSHOT-orange)
![Tests 150](https://img.shields.io/badge/tests-150-brightgreen)
![License MIT](https://img.shields.io/badge/license-MIT-green)

Integration tests for MDB-SQL. Tests exercise the full stack from SQL text through the bridge engine to MDB storage and back.

> **Test inventory and design details**: [ARCHITECTURE.md](doc/ARCHITECTURE.md)

---

## Purpose

This module contains integration tests that verify the MDB-SQL bridge works end-to-end. All tests use `InMemoryFragmentStore` for volatile MDB storage — no filesystem or external services required.

---

## Test Classes

### IntegrationTestBase

Base class for all integration tests. Sets up a per-test `MdbDialectDatabase` (POSTGRESQL) via `DialectEngineFactory.oltp` over an `InMemoryFragmentStore` + `FileTableDescriptorStore` (per-test temp dir) before each test, and closes it after. Provides `execute` / `executeUpdate` helpers that assert `Result` success, and `dialectFor(DialectType)` for other dialects.

```java
class MyTest extends IntegrationTestBase {
    @Test
    void testSomething() {
        // fragmentStore, descriptorStore, dialectDb are available from IntegrationTestBase
        executeUpdate("CREATE TABLE t (id INT)");
        // ...
    }
}
```

### DdlDmlBasicTest

Tests DDL and DML fundamentals:
- `testCreateTableAndInsert` — CREATE TABLE, INSERT, SELECT *
- `testUpdate` — UPDATE with WHERE
- `testDelete` — DELETE with WHERE
- `testDropTable` — DROP TABLE removes table from MDB schema

### SelectQueryTest

Tests SQL query capabilities:
- `testSelectWithWhere` — WHERE clause filtering
- `testSelectWithOrderBy` — ORDER BY ASC/DESC
- `testSelectWithGroupBy` — GROUP BY + COUNT, SUM
- `testSelectWithLimit` — LIMIT + OFFSET

### OlapTest

Tests OLAP engine features:
- `testWindowFunction` — SUM OVER (PARTITION BY ... ORDER BY ...)
- `testCte` — WITH clause (non-recursive CTE)
- `testRollup` — GROUP BY ROLLUP for subtotals

### DialectTest

Tests multi-dialect SQL:
- `testOracleConnectBy` — hierarchical query with CONNECT BY PRIOR
- `testMysqlReplace` — REPLACE INTO (upsert)
- `testPostgresqlOnConflict` — INSERT ... ON CONFLICT DO UPDATE

---

## Running Tests

```bash
# All integration tests (from project root)
mvn test -pl mdb-sql-integration

# All tests in the project
mvn test
```

---

## Test Infrastructure

- **InMemoryFragmentStore** — volatile MDB fragment storage, no disk I/O
- **FileTableDescriptorStore** — JSON-backed `TableDescriptor` persistence in a per-test temp dir
- **JUnit 5** — test framework (`@Test`, `@BeforeEach`, `@AfterEach`)
- **AssertJ** — fluent assertions (`assertThat(...)`)

---

## Adding New Tests

1. Extend `IntegrationTestBase`
2. Use the per-test `dialectDb` (`MdbDialectDatabase`) — or `dialectFor(DialectType)` / `dialectDb.mdbDatabase()` for other dialects / engines
3. Write SQL against the engine
4. Assert results using AssertJ
5. Add the test class name and count to `REQUIREMENTS.md` + `README.md` at root level

```java
class NewFeatureTest extends IntegrationTestBase {

    @Test
    void testNewFeature() {
        // Given
        executeUpdate("CREATE TABLE t (id INT, val VARCHAR(50))");
        executeUpdate("INSERT INTO t VALUES (1, 'hello')");

        // When
        var result = execute("SELECT * FROM t WHERE id = 1");

        // Then
        assertThat(result).isNotNull();
        // ... more assertions
    }
}
```
