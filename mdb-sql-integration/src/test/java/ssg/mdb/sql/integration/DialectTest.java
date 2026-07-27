package ssg.mdb.sql.integration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ssg.mdb.sql.bridge.MdbDialectDatabase;
import ssg.pex.result.Result;
import ssg.pex.sql.dbms.result.QueryResult;
import ssg.pex.sql.dialects.DialectDatabase;

import static org.assertj.core.api.Assertions.assertThat;

class DialectTest extends IntegrationTestBase {

    @BeforeEach
    void createSchema() {
        executeUpdate("CREATE TABLE accounts (id INTEGER NOT NULL, username VARCHAR(50), balance INTEGER)");
    }

    @Test
    void testPostgresqlDialect() {
        MdbDialectDatabase pgDb = dialectFor(DialectDatabase.DialectType.POSTGRESQL);
        Result<Object> result = pgDb.execute(
                "INSERT INTO accounts (id, username, balance) VALUES (1, 'alice', 1000) RETURNING id, username");
        assertThat(result.isSuccess()).isTrue();
        if (result.value() instanceof QueryResult qr) {
            assertThat(qr.rows()).hasSize(1);
            int usernameIdx = qr.columnNames().indexOf("username");
            assertThat(String.valueOf(qr.rows().get(0).getValue(usernameIdx))).isEqualTo("alice");
        }
    }

    @Test
    void testMysqlDialect() {
        MdbDialectDatabase mysqlDb = dialectFor(DialectDatabase.DialectType.MYSQL);
        mysqlDb.execute("INSERT INTO accounts (id, username, balance) VALUES (10, 'bob', 500)");

        Result<Object> result = mysqlDb.execute(
                "INSERT INTO accounts (id, username, balance) VALUES (10, 'bob', 750) " +
                "ON DUPLICATE KEY UPDATE balance = VALUES(balance)");
        assertThat(result.isSuccess()).isTrue();

        QueryResult select = execute("SELECT balance FROM accounts WHERE id = 10");
        assertThat(select.rows()).hasSize(1);
        int balIdx = select.columnNames().indexOf("balance");
        assertThat(((Number) select.rows().get(0).getValue(balIdx)).intValue()).isEqualTo(750);
    }

    @Test
    void testNvlFunction() {
        MdbDialectDatabase oracleDb = dialectFor(DialectDatabase.DialectType.ORACLE);
        executeUpdate("INSERT INTO accounts (id, username, balance) VALUES (20, 'carol', 0)");

        Result<Object> result = oracleDb.execute(
                "SELECT id, NVL(username, 'anonymous') AS display_name FROM accounts WHERE id = 20");
        assertThat(result.isSuccess()).isTrue();
        if (result.value() instanceof QueryResult qr) {
            assertThat(qr.rows()).hasSize(1);
            int nameIdx = qr.columnNames().indexOf("display_name");
            assertThat(String.valueOf(qr.rows().get(0).getValue(nameIdx))).isEqualTo("carol");
        }
    }
}
