# mdb-nosql-integration — Architecture

> Part of the [MDB-SQL project](../../doc/ARCHITECTURE.md).

## Purpose

End-to-end integration tests for `mdb-nosql-bridge`. No production code. Tests
verify the MongoDB and Cassandra dialect databases backed by MDB fragment
storage. All tests use `InMemoryFragmentStore` — no disk I/O.

## Test Suites

Tests are in `src/test/java/ssg/mdb/nosql/integration/`:
- `MongoDbIntegrationTest` — MongoDB CRUD, `MongoQuery` operators
  (`$gt`, `$lt`, `$in`, `$regex`, `$and`, `$or`), `MongoUpdate` operators,
  aggregation pipeline, persistence (commitAll + loadCollection)
- `CassandraIntegrationTest` — CREATE TABLE, INSERT, SELECT WHERE,
  ALLOW FILTERING, COUNT, prepared statements, `executeBatch`, DROP TABLE,
  persistence round-trip
- `NoSqlDialectComplianceTest` — cross-dialect compliance:
  `MongoDbComplianceTest`, `CassandraComplianceTest`, `DialectDifferences`
  (matrix home: [doc/NOSQL_COMPLIANCE.md](../../doc/NOSQL_COMPLIANCE.md))
- `NoSqlPersistenceTest` — `SimpleJson` round-trip, `MdbCollectionSerializer`
  serialize/deserialize, modified-ID tracking, `commitAll()` flush,
  `loadCollection()` reload, partial-fragment decision
- `NoSqlBenchmarkIntegrationTest` — 10k-document insert throughput, filter
  query timing, aggregation pipeline timing, commitAll timing,
  partial-fragment save

## Test Design

All tests set up a fresh `InMemoryFragmentStore` and `NoSqlDialectFactory`
before each test and tear them down after — full isolation, no shared state
between test methods. Given/When/Then structure within test methods.
