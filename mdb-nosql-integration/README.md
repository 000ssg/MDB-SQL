# mdb-nosql-integration

![Java 25](https://img.shields.io/badge/Java-25-blue?logo=openjdk)
![Version 0.2.0-SNAPSHOT](https://img.shields.io/badge/version-0.2.0-SNAPSHOT-orange)
![Tests 114](https://img.shields.io/badge/tests-114-brightgreen)
![License MIT](https://img.shields.io/badge/license-MIT-green)

Integration test suite for the `mdb-nosql-bridge` module. Tests verify end-to-end
behavior of MongoDB and Cassandra dialect databases backed by MDB fragment storage.

---

## Test Suite Overview

**Total: 114 tests** across 5 test classes (6 nested classes for compliance).

All tests use `InMemoryFragmentStore` — no disk I/O required.

| Test Class | Tests | Coverage |
|------------|------:|---------|
| `MongoDbIntegrationTest` | 26 | MongoDB CRUD, MongoQuery operators (`$gt`, `$lt`, `$in`, `$regex`, `$and`, `$or`), MongoUpdate operators, aggregation pipeline, persistence (commitAll + loadCollection) |
| `CassandraIntegrationTest` | 20 | CREATE TABLE, INSERT, SELECT WHERE, ALLOW FILTERING, COUNT, prepared statements, `executeBatch`, DROP TABLE, persistence round-trip |
| `NoSqlDialectComplianceTest` | 42 | Cross-dialect: MongoDbComplianceTest (15), CassandraComplianceTest (14), DialectDifferences (13) |
| `NoSqlPersistenceTest` | 17 | SimpleJson round-trip, MdbCollectionSerializer serialize/deserialize, tracking modified IDs, `commitAll()` flush, `loadCollection()` reload, partial-fragment decision |
| `NoSqlBenchmarkIntegrationTest` | 9 | 10k document insert throughput, filter query timing, aggregation pipeline timing, commitAll timing, partial-fragment save |

---

## Running Tests

```bash
# Gradle (from project root)
./gradlew :mdb-nosql-integration:test

# Maven (from project root)
mvn test -pl mdb-nosql-integration

# Run a specific test class
./gradlew :mdb-nosql-integration:test --tests "ssg.mdb.nosql.integration.MongoDbIntegrationTest"
./gradlew :mdb-nosql-integration:test --tests "ssg.mdb.nosql.integration.NoSqlPersistenceTest"
```

---

## Test Design

All integration tests extend a common base that sets up a fresh `InMemoryFragmentStore`
and `NoSqlDialectFactory` before each test and tears them down after. This guarantees
full isolation — no shared state between test methods.

```java
// Typical test structure
class MongoDbIntegrationTest {
    InMemoryFragmentStore store;
    NoSqlDialectFactory factory;

    @BeforeEach
    void setUp() {
        store   = new InMemoryFragmentStore();
        factory = new NoSqlDialectFactory(store, "public");
    }

    @Test
    void testInsertAndFindWithFilter() {
        // Given
        var mongo = factory.createMongoDb();
        var col   = mongo.getMongoCollection("users");
        col.insertOne(Document.of("name", "Alice", "age", 30));
        col.insertOne(Document.of("name", "Bob",   "age", 22));

        // When
        var found = col.find(MongoQuery.gt("age", 25)).toList();

        // Then
        assertThat(found).hasSize(1);
        assertThat(found.get(0).get("name")).isEqualTo("Alice");
    }
}
```

---

## Dependencies

- `mdb-nosql-bridge` (test scope)
- `pex-nosql-core`, `pex-nosql-dialects` (transitive via bridge)
- `mdb-api` with `InMemoryFragmentStore`
- JUnit 5, AssertJ
