package ssg.mdb.sql.integration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ssg.mdb.sql.bridge.OlapMdbDatabase;
import ssg.pex.result.Result;
import ssg.pex.sql.dbms.result.QueryResult;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests for OLAP-style SQL features: window functions, CTEs, ROLLUP.
 */
class OlapTest extends IntegrationTestBase {

    private OlapMdbDatabase olapDb;

    @BeforeEach
    void setupOlapEngine() {
        olapDb = new OlapMdbDatabase(dialectDb.mdbDatabase());
    }

    @Override
    protected QueryResult execute(String sql) {
        Result<Object> result = olapDb.execute(sql);
        assertThat(result.isSuccess())
                .as("OLAP SQL should succeed: %s\nError: %s", sql,
                        result.isFailure() ? result.error() : null)
                .isTrue();
        Object val = result.value();
        if (val instanceof QueryResult qr) return qr;
        return new QueryResult(List.of(), List.of(), 0L);
    }

    @BeforeEach
    void insertTestData() {
        executeUpdate("CREATE TABLE sales (id INTEGER NOT NULL, category VARCHAR(50), rep VARCHAR(50), amount INTEGER)");
        executeUpdate("INSERT INTO sales (id, category, rep, amount) VALUES (1, 'Software', 'Alice', 5000)");
        executeUpdate("INSERT INTO sales (id, category, rep, amount) VALUES (2, 'Hardware', 'Bob', 3000)");
        executeUpdate("INSERT INTO sales (id, category, rep, amount) VALUES (3, 'Software', 'Carol', 7000)");
        executeUpdate("INSERT INTO sales (id, category, rep, amount) VALUES (4, 'Hardware', 'Alice', 4000)");
        executeUpdate("INSERT INTO sales (id, category, rep, amount) VALUES (5, 'Software', 'Bob', 6000)");
        executeUpdate("INSERT INTO sales (id, category, rep, amount) VALUES (6, 'Services', 'Carol', 2000)");
    }

    @Test
    void testWindowFunction() {
        QueryResult result = execute(
                "SELECT rep, amount, " +
                "ROW_NUMBER() OVER (ORDER BY amount DESC) AS rn " +
                "FROM sales"
        );

        assertThat(result.rows()).hasSize(6);
        assertThat(result.columnNames()).contains("rep", "amount", "rn");

        int rnIdx = result.columnNames().indexOf("rn");
        // Row numbers should be 1..6 (no duplicates, no gaps)
        long distinctRns = result.rows().stream()
                .map(row -> String.valueOf(row.getValue(rnIdx)))
                .distinct()
                .count();
        assertThat(distinctRns).isEqualTo(6);

        // First row (highest amount) should have rn=1
        assertThat(String.valueOf(result.rows().get(0).getValue(rnIdx))).isEqualTo("1");
    }

    @Test
    void testCte() {
        QueryResult result = execute(
                "WITH software_sales AS (" +
                "  SELECT rep, SUM(amount) AS total " +
                "  FROM sales " +
                "  WHERE category = 'Software' " +
                "  GROUP BY rep" +
                ") " +
                "SELECT rep, total FROM software_sales ORDER BY total DESC"
        );

        assertThat(result.rows()).hasSize(3); // Alice(5000), Bob(6000), Carol(7000) → ordered DESC: Carol, Bob, Alice
        assertThat(result.columnNames()).containsExactly("rep", "total");

        int totalIdx = result.columnNames().indexOf("total");
        // Verify descending order
        long first = Long.parseLong(String.valueOf(result.rows().get(0).getValue(totalIdx)));
        long second = Long.parseLong(String.valueOf(result.rows().get(1).getValue(totalIdx)));
        long third = Long.parseLong(String.valueOf(result.rows().get(2).getValue(totalIdx)));
        assertThat(first).isGreaterThanOrEqualTo(second);
        assertThat(second).isGreaterThanOrEqualTo(third);

        // Total software sales: 5000+7000+6000=18000
        assertThat(first + second + third).isEqualTo(18000L);
    }

    @Test
    void testRollup() {
        QueryResult result = execute(
                "SELECT category, rep, SUM(amount) AS total " +
                "FROM sales " +
                "GROUP BY ROLLUP(category, rep)"
        );

        // ROLLUP should produce:
        // - per-category+rep rows (6)
        // - per-category subtotals (3: Software, Hardware, Services)
        // - grand total (1)
        // = 10 rows total (but actual depends on distinct combos)
        assertThat(result.rows()).hasSizeGreaterThan(6);
        assertThat(result.columnNames()).contains("category", "rep", "total");

        // Grand total row (category IS NULL and rep IS NULL) should sum to all amounts
        int catIdx = result.columnNames().indexOf("category");
        int totalIdx = result.columnNames().indexOf("total");

        long grandTotal = result.rows().stream()
                .filter(row -> row.getValue(catIdx) == null)
                .mapToLong(row -> Long.parseLong(String.valueOf(row.getValue(totalIdx))))
                .sum();
        // 5000+3000+7000+4000+6000+2000 = 27000
        assertThat(grandTotal).isEqualTo(27000L);
    }
}
