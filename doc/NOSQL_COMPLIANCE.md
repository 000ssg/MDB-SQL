# MDB NoSQL Dialect Compliance Report

Updated after initial implementation. Tests: `NoSqlDialectComplianceTest`, `MongoDbIntegrationTest`, `CassandraIntegrationTest`, `NoSqlPersistenceTest`, `NoSqlBenchmarkIntegrationTest`.

## Dialect Variants Under Test

| Dialect   | Engine Factory                                   | Notes                                    |
|-----------|--------------------------------------------------|------------------------------------------|
| MONGODB   | `NoSqlDialectFactory.createMongoDb()`            | Document-oriented; query via MongoQuery  |
| CASSANDRA | `NoSqlDialectFactory.createCassandra()`          | Wide-column; query via CQL strings       |

## Feature Support Matrix

| Feature                          | MONGODB | CASSANDRA |
|----------------------------------|---------|-----------|
| insertOne / INSERT               | ✓       | ✓         |
| insertMany / batch INSERT        | ✓       | ✓         |
| find / SELECT *                  | ✓       | ✓         |
| findOne / SELECT ... WHERE (PK)  | ✓       | ✓         |
| updateOne / UPDATE WHERE PK      | ✓       | ✓         |
| updateMany / UPDATE WHERE filter | ✓       | ✗ (CQL updates require PK)  |
| replaceOne                       | ✓       | ✗         |
| deleteOne / DELETE WHERE PK      | ✓       | ✓         |
| deleteMany / DELETE WHERE filter | ✓       | ✗ (CQL deletes require PK)  |
| count() / COUNT(*)               | ✓       | ✓         |
| count(filter)                    | ✓       | ✗ (via ALLOW FILTERING)     |
| distinct                         | ✓       | ✗ (manual)                  |
| aggregate pipeline ($match)      | ✓       | ✗         |
| aggregate pipeline ($group)      | ✓       | ✗         |
| aggregate pipeline ($sort)       | ✓       | ✗         |
| aggregate pipeline ($project)    | ✓       | ✗         |
| aggregate pipeline ($limit/$skip)| ✓       | ✗         |
| Prepared statements              | ✗       | ✓         |
| Batch statements                 | ✓ (insertMany) | ✓ (executeBatch) |
| TTL                              | ✗       | ✗ (simulated; in-memory only) |
| CREATE TABLE / createCollection  | ✗ (implicit) | ✓         |
| DROP TABLE / dropCollection      | ✓       | ✓         |
| createIndex                      | ✓       | ✗         |
| Multiple keyspaces / databases   | ✓       | ✓         |
| SELECT with WHERE ALLOW FILTERING| ✗       | ✓         |
| MDB persist via commitAll()      | ✓       | ✓         |
| Reload from MDB via loadCollection()| ✓    | ✓         |
| Partial fragment decision        | ✓       | ✓         |
| Modified ID tracking             | ✓       | ✓         |

## Behavioral Differences

| Behavior                    | MongoDB                                      | Cassandra                                   |
|-----------------------------|----------------------------------------------|---------------------------------------------|
| **Query language**          | Document filter (`Document.of(...)`)         | CQL string (`"SELECT ... WHERE ..."`)        |
| **Schema definition**       | Schemaless (implicit from first insert)      | Schema declared via CREATE TABLE             |
| **Collection access**       | `getMongoCollection(name)` → `MongoCollection` | `connect(keyspace)` → `CassandraSession`   |
| **Results**                 | `FindResult` / `List<Document>`              | `CassandraResultSet` (rows as `Map<String, Object>`) |
| **Write result**            | `WriteResult` with `insertedCount`, `modifiedCount` | No WriteResult — verify via SELECT  |
| **Batch write**             | `insertMany(List<Document>)`                 | `executeBatch(String... cqls)`               |
| **Aggregation**             | Pipeline stages (`$match`, `$group`, etc.)   | Not natively supported (use SELECT)          |
| **Filter semantics**        | Rich operators (`$gt`, `$lt`, `$in`, `$ne`, `$regex`) | CQL WHERE with `=`, `ALLOW FILTERING` |
| **Update operators**        | `$set`, `$unset`, `$inc`, `$push`, `$pull`   | `SET col = value` in CQL                     |
| **Delete semantics**        | deleteOne/deleteMany with filter             | DELETE WHERE PK (full partition key required) |
| **Prepared statements**     | Not applicable                               | `session.prepare(cql)` + `execute(stmt, ...)` |
| **Keyspace/namespace**      | Database-level (no keyspace concept)         | Keyspace: `session.connect("keyspace")`      |

## MDB Persistence Layer

All data is stored in MDB fragments using the `mdb-nosql-bridge` module:

- **Storage key**: `<snapshot="">/public/nosql_<collection>/_data/<fragId=0>`
- **Format**: Custom binary format (count + per-doc: id-length + id + json-length + json)
- **Serializer**: `MdbCollectionSerializer` (pure Java, no external libs)
- **JSON engine**: `SimpleJson` (custom minimal JSON parser/serializer, no external deps)
- **Tracking**: `TrackingNoSqlCollection` tracks modified `_id`s for partial-fragment analysis
- **Partial decision**: `PartialFragmentDecider.preferPartial(modified, total)` — partial when < 25% modified

## Grammar Files

The NoSQL grammars are defined in the PEX `pex-nosql` module and referenced here:

| Grammar | Path | Covers |
|---------|------|--------|
| `nosql-query.ebnf` | `pex-nosql-core/src/main/resources/grammar/` | Filter operators (`$eq`, `$gt`, `$in`, `$regex`, `$and`, `$or`, etc.), dot-notation field paths, value comparisons |
| `nosql-operations.ebnf` | `pex-nosql-core/src/main/resources/grammar/` | CRUD operations (insertOne, insertMany, find, updateOne, deleteMany), update operators (`$set`, `$inc`, `$push`, `$pull`), aggregation pipeline stages |
| `mongodb.ebnf` | `pex-nosql-dialects/src/main/resources/grammar/` | `MongoQuery` / `MongoUpdate` / `MongoPipeline` DSL builder methods and operator combinations |
| `cassandra.ebnf` | `pex-nosql-dialects/src/main/resources/grammar/` | Full CQL grammar: DDL (`CREATE TABLE`, `DROP TABLE`), DML (`INSERT`, `UPDATE`, `DELETE`), query (`SELECT`, `WHERE`, `ALLOW FILTERING`, `LIMIT`), prepared statements, batch CQL |

---

## Known Limitations

| Issue                                    | Dialect    | Status                                                                 |
|------------------------------------------|------------|------------------------------------------------------------------------|
| CQL DISTINCT not natively exposed        | CASSANDRA  | Use SELECT and deduplicate at application layer                        |
| CQL TTL                                  | CASSANDRA  | TTL is parsed but ignored in in-memory engine                          |
| Partial `.pfrag` write not wired         | Both       | `analysePartialFragments()` returns the decision but does not yet call `RowStore.writePartialFragment()` — same pattern as SQL bridge |
| Cassandra wide-table partition key filter | CASSANDRA | Complex partition key queries require ALLOW FILTERING; not optimized   |

## Test Results (last run)

```
Tests run: 114, Failures: 0, Errors: 0, Skipped: 0
```

Run with:
```bash
./gradlew :mdb-nosql-integration:test
```

## Test Suite Structure

| Test Class                       | Tests | Coverage                                                              |
|----------------------------------|-------|-----------------------------------------------------------------------|
| `NoSqlPersistenceTest`           | 17    | SimpleJson round-trip, serializer, tracking IDs, commitAll, reload    |
| `MongoDbIntegrationTest`         | 26    | CRUD, query operators, update operators, aggregation, persistence      |
| `CassandraIntegrationTest`       | 20    | DDL/DML, SELECT WHERE, prepared/batch stmts, COUNT, persistence        |
| `NoSqlDialectComplianceTest`     | 42    | Nested: MongoDbComplianceTest (15), CassandraComplianceTest (14), DialectDifferences (13) |
| `NoSqlBenchmarkIntegrationTest`  | 9     | 10k insert, filter query, aggregation, commitAll timing, partial save  |

## Change History

| Commit   | Change                                        | Tests | Compliance Impact           |
|----------|-----------------------------------------------|------:|-----------------------------|
| `(docs)` | Grammar Files section, Change History update  | 114   | Documentation added         |
| `(init)` | Initial mdb-nosql-bridge + integration tests  | 114   | Full matrix coverage added  |
