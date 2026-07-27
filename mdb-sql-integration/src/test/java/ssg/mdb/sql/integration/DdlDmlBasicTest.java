package ssg.mdb.sql.integration;

import org.junit.jupiter.api.Test;
import ssg.pex.sql.dbms.result.QueryResult;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Basic DDL (CREATE/DROP TABLE) and DML (INSERT/UPDATE/DELETE/SELECT) tests.
 */
class DdlDmlBasicTest extends IntegrationTestBase {

    @Test
    void testCreateTableAndInsert() {
        executeUpdate("CREATE TABLE products (id INTEGER NOT NULL, name VARCHAR(100))");
        executeUpdate("INSERT INTO products (id, name) VALUES (1, 'Apple')");
        executeUpdate("INSERT INTO products (id, name) VALUES (2, 'Banana')");
        executeUpdate("INSERT INTO products (id, name) VALUES (3, 'Cherry')");

        QueryResult result = execute("SELECT * FROM products");

        assertThat(result.rows()).hasSize(3);
        assertThat(result.columnNames()).containsExactlyInAnyOrder("id", "name");

        // Verify first row has expected values
        boolean foundApple = result.rows().stream()
                .anyMatch(row -> "Apple".equals(String.valueOf(row.getValue(result.columnNames().indexOf("name")))));
        assertThat(foundApple).as("Expected 'Apple' in results").isTrue();
    }

    @Test
    void testUpdate() {
        executeUpdate("CREATE TABLE items (id INTEGER NOT NULL, value VARCHAR(50))");
        executeUpdate("INSERT INTO items (id, value) VALUES (1, 'original')");
        executeUpdate("INSERT INTO items (id, value) VALUES (2, 'keep')");

        executeUpdate("UPDATE items SET value = 'modified' WHERE id = 1");

        QueryResult result = execute("SELECT * FROM items WHERE id = 1");
        assertThat(result.rows()).hasSize(1);

        int valueIdx = result.columnNames().indexOf("value");
        assertThat(String.valueOf(result.rows().get(0).getValue(valueIdx))).isEqualTo("modified");

        // Verify second row unchanged
        QueryResult result2 = execute("SELECT * FROM items WHERE id = 2");
        assertThat(result2.rows()).hasSize(1);
        assertThat(String.valueOf(result2.rows().get(0).getValue(valueIdx))).isEqualTo("keep");
    }

    @Test
    void testDelete() {
        executeUpdate("CREATE TABLE orders (id INTEGER NOT NULL, amount INTEGER)");
        executeUpdate("INSERT INTO orders (id, amount) VALUES (1, 100)");
        executeUpdate("INSERT INTO orders (id, amount) VALUES (2, 200)");
        executeUpdate("INSERT INTO orders (id, amount) VALUES (3, 300)");

        executeUpdate("DELETE FROM orders WHERE id = 2");

        QueryResult result = execute("SELECT * FROM orders");
        assertThat(result.rows()).hasSize(2);

        int idIdx = result.columnNames().indexOf("id");
        boolean row2Present = result.rows().stream()
                .anyMatch(row -> "2".equals(String.valueOf(row.getValue(idIdx))));
        assertThat(row2Present).as("Row with id=2 should have been deleted").isFalse();
    }

    @Test
    void testDropTable() {
        executeUpdate("CREATE TABLE temp_table (id INTEGER NOT NULL, data VARCHAR(50))");
        executeUpdate("INSERT INTO temp_table (id, data) VALUES (1, 'test')");

        // Drop the table
        executeUpdate("DROP TABLE temp_table");

        // Re-create the table - should succeed without errors
        executeUpdate("CREATE TABLE temp_table (id INTEGER NOT NULL, data VARCHAR(50), extra INTEGER)");
        executeUpdate("INSERT INTO temp_table (id, data, extra) VALUES (10, 'new', 99)");

        QueryResult result = execute("SELECT * FROM temp_table");
        assertThat(result.rows()).hasSize(1);
        assertThat(result.columnNames()).contains("extra");
    }
}
