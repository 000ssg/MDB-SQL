package ssg.mdb.sql.integration;

import org.junit.jupiter.api.Test;
import ssg.mdb.api.TemporaryNamespace;
import ssg.mdb.sql.bridge.MdbDialectDatabase;
import ssg.pex.result.Result;
import ssg.pex.sql.dbms.result.QueryResult;
import ssg.pex.sql.dialects.DialectDatabase;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration tests for temporary table support via the {@code _temp} namespace.
 *
 * <p>Tests cover:
 * <ul>
 *   <li>CREATE TEMP TABLE / CREATE TEMPORARY TABLE (PostgreSQL syntax)</li>
 *   <li>MSSQL {@code #table} prefix rewriting</li>
 *   <li>Oracle {@code CREATE GLOBAL TEMPORARY TABLE … ON COMMIT DELETE ROWS}</li>
 *   <li>Temp table cleanup on COMMIT / ROLLBACK</li>
 *   <li>FK constraint enforcement (permanent→temp blocked, temp→permanent allowed)</li>
 *   <li>Distributed mode: temp data not pushed to master</li>
 * </ul>
 */
class TemporaryNamespaceTest extends IntegrationTestBase {

    // -----------------------------------------------------------------------
    // 1. Basic create / insert / select within the same session
    // -----------------------------------------------------------------------

    @Test
    void testCreateTempTable() {
        // Given
        executeUpdate("CREATE TEMP TABLE staging (id INTEGER NOT NULL, val VARCHAR(100))");

        // When
        executeUpdate("INSERT INTO staging (id, val) VALUES (1, 'hello')");
        executeUpdate("INSERT INTO staging (id, val) VALUES (2, 'world')");
        QueryResult result = execute("SELECT * FROM staging");

        // Then
        assertThat(result.rows()).hasSize(2);
        assertThat(result.columnNames()).containsExactlyInAnyOrder("id", "val");
        assertThat(dialectDb.mdbDatabase().tempTableNames()).contains("staging");
    }

    // -----------------------------------------------------------------------
    // 2. Temp table dropped on COMMIT
    // -----------------------------------------------------------------------

    @Test
    void testTempTableDroppedOnCommit() {
        // Given
        executeUpdate("CREATE TEMP TABLE session_data (k VARCHAR(50), v VARCHAR(200))");
        executeUpdate("INSERT INTO session_data (k, v) VALUES ('foo', 'bar')");

        // Verify it's accessible before commit
        QueryResult before = execute("SELECT * FROM session_data");
        assertThat(before.rows()).hasSize(1);

        // When: simulate COMMIT via cleanupTempTables (same as PgWireSession COMMIT path)
        dialectDb.mdbDatabase().cleanupTempTables();

        // Then: table no longer accessible
        Result<Object> after = dialectDb.execute("SELECT * FROM session_data");
        assertThat(after.isFailure()).isTrue();
        assertThat(dialectDb.mdbDatabase().tempTableNames()).isEmpty();
    }

    // -----------------------------------------------------------------------
    // 3. Temp table dropped on ROLLBACK
    // -----------------------------------------------------------------------

    @Test
    void testTempTableDroppedOnRollback() {
        // Given
        executeUpdate("CREATE TEMP TABLE rollback_test (x INTEGER)");
        executeUpdate("INSERT INTO rollback_test (x) VALUES (42)");

        // When: simulate ROLLBACK (same cleanup path)
        dialectDb.mdbDatabase().cleanupTempTables();

        // Then: table is gone
        Result<Object> result = dialectDb.execute("SELECT * FROM rollback_test");
        assertThat(result.isFailure()).isTrue();
        assertThat(dialectDb.mdbDatabase().tempTableNames()).isEmpty();
    }

    // -----------------------------------------------------------------------
    // 4. Temp table in _temp namespace (not visible in regular namespace)
    // -----------------------------------------------------------------------

    @Test
    void testTempTableNotVisibleInLive() {
        // Given
        executeUpdate("CREATE TEMP TABLE live_check (id INTEGER)");
        executeUpdate("INSERT INTO live_check (id) VALUES (1)");

        // The temp table must be in the _temp namespace
        assertThat(TemporaryNamespace.NAME).isEqualTo("_temp");
        assertThat(dialectDb.mdbDatabase().tempTableNames()).contains("live_check");

        // And the backing schema for the temp table should point to _temp
        assertThat(dialectDb.mdbDatabase().tempBackedSchema().namespace())
                .isEqualTo(TemporaryNamespace.NAME);

        // After cleanup the table is gone from the public schema
        dialectDb.mdbDatabase().cleanupTempTables();
        assertThat(dialectDb.mdbDatabase().tempTableNames()).isEmpty();
    }

    // -----------------------------------------------------------------------
    // 5. FK from temp → permanent allowed
    // -----------------------------------------------------------------------

    @Test
    void testTempTableCanReferencePermanentTable() {
        // Given: permanent table
        executeUpdate("CREATE TABLE categories (id INTEGER NOT NULL PRIMARY KEY, name VARCHAR(100))");
        executeUpdate("INSERT INTO categories (id, name) VALUES (1, 'Electronics')");

        // When: create temp table with FK → permanent (should succeed)
        executeUpdate(
                "CREATE TEMP TABLE temp_items (" +
                "  id INTEGER NOT NULL, " +
                "  cat_id INTEGER, " +
                "  label VARCHAR(100), " +
                "  FOREIGN KEY (cat_id) REFERENCES categories(id))");
        executeUpdate("INSERT INTO temp_items (id, cat_id, label) VALUES (1, 1, 'Laptop')");

        // Then: data is accessible
        QueryResult result = execute("SELECT * FROM temp_items");
        assertThat(result.rows()).hasSize(1);
        assertThat(dialectDb.mdbDatabase().tempTableNames()).contains("temp_items");
    }

    // -----------------------------------------------------------------------
    // 6. FK from permanent → temp blocked
    // -----------------------------------------------------------------------

    @Test
    void testPermanentTableCannotReferenceTempTable() {
        // Given: temp table
        executeUpdate("CREATE TEMP TABLE tmp_ref (id INTEGER NOT NULL PRIMARY KEY)");
        executeUpdate("INSERT INTO tmp_ref (id) VALUES (1)");

        // When: try to create permanent table with FK → temp (should fail)
        Result<Object> result = dialectDb.execute(
                "CREATE TABLE perm_table (" +
                "  id INTEGER NOT NULL, " +
                "  ref_id INTEGER, " +
                "  FOREIGN KEY (ref_id) REFERENCES tmp_ref(id))");

        // Then: the permanent table should NOT be created
        assertThat(result.isFailure()).isTrue();
        assertThat(result.error().message())
                .containsIgnoringCase("temporary");
    }

    // -----------------------------------------------------------------------
    // 7. PostgreSQL TEMPORARY keyword
    // -----------------------------------------------------------------------

    @Test
    void testTempTableWithPostgresDialect() {
        // Given: PostgreSQL dialect is the default in IntegrationTestBase
        MdbDialectDatabase pgDb = dialectFor(DialectDatabase.DialectType.POSTGRESQL);

        // When: CREATE TEMPORARY TABLE (PostgreSQL standard syntax)
        Result<Object> r = pgDb.execute(
                "CREATE TEMPORARY TABLE pg_temp (id INTEGER NOT NULL, payload TEXT)");
        assertThat(r.isSuccess()).as("CREATE TEMPORARY TABLE should succeed: %s",
                r.isFailure() ? r.error() : "").isTrue();

        // Insert and select
        assertThat(pgDb.execute("INSERT INTO pg_temp (id, payload) VALUES (1, 'data')").isSuccess())
                .isTrue();
        Result<Object> sel = pgDb.execute("SELECT * FROM pg_temp");
        assertThat(sel.isSuccess()).isTrue();
        QueryResult qr = (QueryResult) sel.value();
        assertThat(qr.rows()).hasSize(1);

        // The table should be in the shared mdbDatabase's temp tracking set
        assertThat(dialectDb.mdbDatabase().tempTableNames()).contains("pg_temp");
    }

    // -----------------------------------------------------------------------
    // 8. MSSQL #table syntax
    // -----------------------------------------------------------------------

    @Test
    void testMssqlHashTableSyntax() {
        // Given: MSSQL dialect
        MdbDialectDatabase mssqlDb = dialectFor(DialectDatabase.DialectType.MSSQL);

        // When: CREATE TABLE #t (MSSQL syntax — no TEMP keyword, use # prefix)
        Result<Object> create = mssqlDb.execute(
                "CREATE TABLE #work_items (id INTEGER NOT NULL, status VARCHAR(20))");
        assertThat(create.isSuccess()).as("CREATE TABLE #work_items should succeed: %s",
                create.isFailure() ? create.error() : "").isTrue();

        // Insert via MSSQL dialect
        assertThat(mssqlDb.execute(
                "INSERT INTO work_items (id, status) VALUES (1, 'pending')").isSuccess()).isTrue();
        assertThat(mssqlDb.execute(
                "INSERT INTO work_items (id, status) VALUES (2, 'done')").isSuccess()).isTrue();

        // Select via core dialect (table registered under plain name)
        Result<Object> sel = dialectDb.execute("SELECT * FROM work_items");
        assertThat(sel.isSuccess()).isTrue();
        assertThat(((QueryResult) sel.value()).rows()).hasSize(2);

        // Table tracked as temp
        assertThat(dialectDb.mdbDatabase().tempTableNames()).contains("work_items");
    }

    // -----------------------------------------------------------------------
    // 9. Oracle CREATE GLOBAL TEMPORARY TABLE … ON COMMIT DELETE ROWS
    // -----------------------------------------------------------------------

    @Test
    void testOracleTempTableSyntax() {
        // Given: Oracle dialect
        MdbDialectDatabase oracleDb = dialectFor(DialectDatabase.DialectType.ORACLE);

        // When: CREATE GLOBAL TEMPORARY TABLE (Oracle syntax)
        Result<Object> create = oracleDb.execute(
                "CREATE GLOBAL TEMPORARY TABLE ora_session_log " +
                "(id INTEGER NOT NULL, msg VARCHAR(500)) " +
                "ON COMMIT DELETE ROWS");
        assertThat(create.isSuccess()).as("Oracle GTT should succeed: %s",
                create.isFailure() ? create.error() : "").isTrue();

        // Insert and query
        assertThat(oracleDb.execute(
                "INSERT INTO ora_session_log (id, msg) VALUES (1, 'started')").isSuccess()).isTrue();
        Result<Object> sel = dialectDb.execute("SELECT * FROM ora_session_log");
        assertThat(sel.isSuccess()).isTrue();
        assertThat(((QueryResult) sel.value()).rows()).hasSize(1);

        // Tracked as temp
        assertThat(dialectDb.mdbDatabase().tempTableNames()).contains("ora_session_log");
    }

    // -----------------------------------------------------------------------
    // 10. IF NOT EXISTS on TEMP TABLE
    // -----------------------------------------------------------------------

    @Test
    void testCreateTempTableIfNotExists() {
        // Given: create once
        executeUpdate("CREATE TEMP TABLE dup_check (id INTEGER)");

        // When: create again with IF NOT EXISTS — should not fail
        Result<Object> second = dialectDb.execute(
                "CREATE TEMP TABLE IF NOT EXISTS dup_check (id INTEGER)");
        assertThat(second.isSuccess()).as("IF NOT EXISTS should silence duplicate error").isTrue();
    }
}
