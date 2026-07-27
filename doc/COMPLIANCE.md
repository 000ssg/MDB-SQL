# MDB-SQL Dialect Compliance Report

Updated on each commit. Tests: `SqlDialectComplianceTest`

## Dialect Variants Under Test

| Dialect    | Engine Factory                                | Notes                              |
|------------|-----------------------------------------------|------------------------------------|
| POSTGRESQL | `DialectEngineFactory.oltp(..., POSTGRESQL)`  | Default dialect                    |
| MYSQL      | `DialectEngineFactory.oltp(..., MYSQL)`       | MySQL-compatible syntax            |
| ORACLE     | `DialectEngineFactory.oltp(..., ORACLE)`      | GTT, NVL, ROWNUM, MERGE            |
| MSSQL      | `DialectEngineFactory.oltp(..., MSSQL)`       | #temp, TOP, ISNULL, MERGE          |

## Feature Support Matrix

| Feature                   | POSTGRESQL | MYSQL | ORACLE | MSSQL |
|---------------------------|------------|-------|--------|-------|
| CREATE TABLE              | ✓          | ✓     | ✓      | ✓     |
| DROP TABLE                | ✓          | ✓     | ✓      | ✓     |
| ALTER TABLE ADD COLUMN    | ✓          | ✓     | ✓      | ✓     |
| DEFAULT column values     | ✓          | ✓     | ✓      | ✓     |
| INSERT                    | ✓          | ✓     | ✓      | ✓     |
| UPDATE                    | ✓          | ✓     | ✓      | ✓     |
| DELETE                    | ✓          | ✓     | ✓      | ✓     |
| executeBatch(Stream)      | ✓          | ✓     | ✓      | ✓     |
| SELECT WHERE              | ✓          | ✓     | ✓      | ✓     |
| JOIN (hash-join)          | ✓          | ✓     | ✓      | ✓     |
| GROUP BY                  | ✓          | ✓     | ✓      | ✓     |
| ORDER BY                  | ✓          | ✓     | ✓      | ✓     |
| Window functions          | ✓          | ✓     | ✓      | ✓     |
| CTEs (WITH)               | ✓          | ✓     | ✓      | ✓     |
| ROLLUP/CUBE               | ✓          | ✓     | ✓      | ✓     |
| Temp tables               | TEMP/TEMPORARY | TEMPORARY | GTT ON COMMIT DELETE ROWS | #tableName |
| ON CONFLICT DO NOTHING    | ✓          | ✗     | ✗      | ✗     |
| ON CONFLICT DO UPDATE     | ✓ (syntax accepted; PK dedup is best-effort) | ✗ | ✗ | ✗ |
| ON DUPLICATE KEY UPDATE   | ✗          | ✓     | ✗      | ✗     |
| REPLACE INTO              | ✗          | ✓     | ✗      | ✗     |
| MERGE INTO                | ✗          | ✗     | ✓ (syntax accepted; MATCHED UPDATE best-effort) | ✗ (parse error) |
| RETURNING clause          | ✓          | ✗     | ✗      | ✗     |
| ILIKE                     | ✓          | ✗     | ✗      | ✗     |
| NVL()                     | ✗          | ✗     | ✓      | ✗     |
| ISNULL()                  | ✗          | ✗     | ✗      | ✓     |
| COALESCE()                | ✓          | ✓     | ✗      | ✗     |
| TOP N                     | ✗          | ✗     | ✗      | ✓     |
| ROWNUM                    | ✗          | ✗     | ✓      | ✗     |
| FK: perm→temp blocked     | ✓          | ✓     | ✓      | ✓     |
| FK: temp→perm allowed     | ✓          | ✓     | ✓      | ✓     |

## Dialect Differences

| Behavior                   | PostgreSQL                    | MySQL                      | Oracle                                     | MSSQL                          |
|----------------------------|-------------------------------|----------------------------|--------------------------------------------|--------------------------------|
| **Row limiting**           | `LIMIT n`                     | `LIMIT n`                  | `WHERE ROWNUM <= n`                        | `TOP n`                        |
| **NULL coalescing**        | `COALESCE(x, d)`              | `COALESCE(x, d)`           | `NVL(x, d)`                                | `ISNULL(x, d)`                 |
| **Case-insensitive search**| `ILIKE`                       | `UPPER(x) LIKE`            | `UPPER(x) LIKE`                            | `UPPER(x) LIKE`                |
| **Upsert**                 | `ON CONFLICT DO`              | `ON DUPLICATE KEY UPDATE`  | `MERGE INTO`                               | `MERGE INTO` (not yet parsed)  |
| **Temp tables**            | `CREATE TEMP TABLE t`         | `CREATE TEMPORARY TABLE t` | `CREATE GLOBAL TEMPORARY TABLE t ON COMMIT DELETE ROWS` | `CREATE TABLE #t` |
| **RETURNING**              | ✓ after INSERT                | ✗                          | ✗                                          | ✗ (OUTPUT clause not supported)|
| **Identity/sequence**      | `SERIAL` (if supported)       | `AUTO_INCREMENT`           | `SEQUENCE`                                 | `IDENTITY`                     |

## Known Limitations

| Issue                                    | Dialect   | Status                                                              |
|------------------------------------------|-----------|---------------------------------------------------------------------|
| MERGE INTO parse error                   | MSSQL     | `MERGE` token not recognized by PEX MSSQL parser; workaround: separate UPDATE + INSERT |
| ON CONFLICT DO UPDATE — PK dedup         | POSTGRESQL | Conflict UPDATE inserts new row rather than updating in-place; PK uniqueness is best-effort |
| MERGE WHEN MATCHED UPDATE                | ORACLE    | Syntax accepted; MATCHED UPDATE branch may not apply changes in all cases |
| COALESCE on NULL column                  | POSTGRESQL | Returns `null` string when column omitted from INSERT (engine may not store SQL NULL) |
| SERIAL / AUTO_INCREMENT                  | All       | Auto-increment syntax supported varies; test documents availability per build |

## Test Results (last run)

```
Tests run: 83, Failures: 0, Errors: 0, Skipped: 0
```

Run with:
```bash
mvn test -pl mdb-sql-integration -Dtest=SqlDialectComplianceTest
```

## Test Suite Structure

| Nested Class           | Tests | Coverage                                                    |
|------------------------|-------|-------------------------------------------------------------|
| `DdlCompliance`        | 24    | CREATE TABLE, DROP TABLE, temp syntax (×4), ADD COLUMN, DEFAULT values (×4 dialects each) |
| `DmlCompliance`        | 24    | INSERT/SELECT, UPDATE, DELETE, batch(Stream), WHERE filter, INNER JOIN (×4 dialects each) |
| `UpsertCompliance`     | 5     | PG ON CONFLICT DO NOTHING, PG ON CONFLICT DO UPDATE, MySQL ON DUPLICATE KEY, Oracle MERGE, MSSQL MERGE |
| `OlapCompliance`       | 16    | GROUP BY, ROW_NUMBER window, CTE, ROLLUP (×4 dialects each) |
| `ForeignKeyCompliance` | 8     | perm→temp FK blocked, temp→perm FK allowed (×4 dialects each) |
| `DialectDifferences`   | 6     | Row limiting, NULL handling, case-insensitive search, temp syntax, RETURNING, auto-increment |

## Change History

| Commit   | Change                                      | Compliance Impact              |
|----------|---------------------------------------------|--------------------------------|
| 602dc70  | Temp table support all dialects             | TEMP: all ✓                    |
| bdb3c5a  | executeBatch(Stream), ON CONFLICT early-out | Batch: all ✓                   |
| *(this)* | SqlDialectComplianceTest (83 tests)         | Full matrix coverage added     |
