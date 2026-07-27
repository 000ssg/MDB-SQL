package ssg.mdb.sql.integration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ssg.pex.sql.dbms.result.QueryResult;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests for SELECT queries: WHERE, JOIN, GROUP BY, ORDER BY.
 */
class SelectQueryTest extends IntegrationTestBase {

    @BeforeEach
    void insertTestData() {
        executeUpdate("CREATE TABLE employees (id INTEGER NOT NULL, name VARCHAR(100), department_id INTEGER, salary INTEGER)");
        executeUpdate("INSERT INTO employees (id, name, department_id, salary) VALUES (1, 'Alice', 10, 70000)");
        executeUpdate("INSERT INTO employees (id, name, department_id, salary) VALUES (2, 'Bob', 20, 50000)");
        executeUpdate("INSERT INTO employees (id, name, department_id, salary) VALUES (3, 'Carol', 10, 80000)");
        executeUpdate("INSERT INTO employees (id, name, department_id, salary) VALUES (4, 'Dave', 20, 60000)");
        executeUpdate("INSERT INTO employees (id, name, department_id, salary) VALUES (5, 'Eve', 10, 90000)");

        executeUpdate("CREATE TABLE departments (id INTEGER NOT NULL, name VARCHAR(100))");
        executeUpdate("INSERT INTO departments (id, name) VALUES (10, 'Engineering')");
        executeUpdate("INSERT INTO departments (id, name) VALUES (20, 'Marketing')");
    }

    @Test
    void testSelectWithWhere() {
        QueryResult result = execute("SELECT id, name, salary FROM employees WHERE salary > 65000");

        assertThat(result.rows()).hasSize(3); // Alice(70k), Carol(80k), Eve(90k)
        assertThat(result.columnNames()).containsExactly("id", "name", "salary");

        int salaryIdx = result.columnNames().indexOf("salary");
        result.rows().forEach(row -> {
            int salary = Integer.parseInt(String.valueOf(row.getValue(salaryIdx)));
            assertThat(salary).as("salary should be > 65000").isGreaterThan(65000);
        });
    }

    @Test
    void testSelectWithJoin() {
        QueryResult result = execute(
                "SELECT e.name, d.name AS department " +
                "FROM employees e " +
                "INNER JOIN departments d ON e.department_id = d.id " +
                "WHERE d.name = 'Engineering'"
        );

        assertThat(result.rows()).hasSize(3); // Alice, Carol, Eve
        assertThat(result.columnNames()).contains("name", "department");

        int deptIdx = result.columnNames().indexOf("department");
        result.rows().forEach(row ->
                assertThat(String.valueOf(row.getValue(deptIdx))).isEqualTo("Engineering")
        );
    }

    @Test
    void testSelectWithGroupBy() {
        QueryResult result = execute(
                "SELECT department_id, COUNT(*) AS employee_count " +
                "FROM employees " +
                "GROUP BY department_id"
        );

        assertThat(result.rows()).hasSize(2); // two departments
        assertThat(result.columnNames()).contains("department_id", "employee_count");

        // Find department 10 (Engineering) - should have 3 employees
        int deptIdx = result.columnNames().indexOf("department_id");
        int countIdx = result.columnNames().indexOf("employee_count");
        long engCount = result.rows().stream()
                .filter(row -> "10".equals(String.valueOf(row.getValue(deptIdx))))
                .mapToLong(row -> Long.parseLong(String.valueOf(row.getValue(countIdx))))
                .sum();
        assertThat(engCount).isEqualTo(3L);
    }

    @Test
    void testSelectWithOrderBy() {
        QueryResult result = execute(
                "SELECT id, name, salary FROM employees ORDER BY salary DESC"
        );

        assertThat(result.rows()).hasSize(5);
        int salaryIdx = result.columnNames().indexOf("salary");

        List<Integer> salaries = result.rows().stream()
                .map(row -> Integer.parseInt(String.valueOf(row.getValue(salaryIdx))))
                .toList();

        // Verify descending order
        for (int i = 0; i < salaries.size() - 1; i++) {
            assertThat(salaries.get(i))
                    .as("salary at index %d should be >= salary at index %d", i, i + 1)
                    .isGreaterThanOrEqualTo(salaries.get(i + 1));
        }

        // Highest salary first (Eve = 90000)
        assertThat(salaries.get(0)).isEqualTo(90000);
    }
}
