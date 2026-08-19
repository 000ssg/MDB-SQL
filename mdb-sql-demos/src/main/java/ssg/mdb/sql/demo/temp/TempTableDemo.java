package ssg.mdb.sql.demo.temp;

import ssg.mdb.api.FragmentStore;
import ssg.mdb.api.TableDescriptorStore;
import ssg.mdb.server.InMemoryFragmentStore;
import ssg.mdb.server.FileTableDescriptorStore;
import ssg.mdb.sql.bridge.DialectEngineFactory;
import ssg.pex.result.Result;
import ssg.pex.sql.dialects.DialectDatabase;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Demonstrates temporary table creation across SQL dialects:
 * TEMP, TEMPORARY, GTT (global temporary), and #temp tables.
 */
public final class TempTableDemo {

    private TempTableDemo() {}

    public static void main(String[] args) throws Exception {
        System.out.println("--- MDB-SQL Temp Table Demo ---");

        var store = new InMemoryFragmentStore();
        var descriptors = new FileTableDescriptorStore(Files.createTempDirectory("mdb-desc-store-"));
        Path basePath = Files.createTempDirectory("mdb-temp-demo-");

        String[] dialectNames = {"PostgreSQL", "MySQL", "Oracle", "MSSQL"};
        DialectDatabase.DialectType[] dialects = {
            DialectDatabase.DialectType.POSTGRESQL,
            DialectDatabase.DialectType.MYSQL,
            DialectDatabase.DialectType.ORACLE,
            DialectDatabase.DialectType.MSSQL
        };

        for (int i = 0; i < dialectNames.length; i++) {
            String name = dialectNames[i];
            DialectDatabase.DialectType type = dialects[i];
            System.out.println("\n--- " + name + " ---");

            var ns = "temp_" + name.toLowerCase();
            try (var db = DialectEngineFactory.oltp(
                    store, descriptors, null, basePath, ns, "", type)) {

                if (name.equals("PostgreSQL")) {
                    db.execute("CREATE TEMP TABLE session_data (id INT, data VARCHAR(100))");
                    db.execute("INSERT INTO session_data VALUES (1, 'temp_row')");
                    System.out.println("  TEMP TABLE: created and inserted");
                } else if (name.equals("MySQL")) {
                    db.execute("CREATE TEMPORARY TABLE session_data (id INT, data VARCHAR(100))");
                    db.execute("INSERT INTO session_data VALUES (1, 'temp_row')");
                    System.out.println("  TEMPORARY TABLE: created and inserted");
                } else if (name.equals("Oracle")) {
                    db.execute("CREATE GLOBAL TEMPORARY TABLE session_data (id INT, data VARCHAR2(100)) ON COMMIT DELETE ROWS");
                    db.execute("INSERT INTO session_data VALUES (1, 'temp_row')");
                    System.out.println("  GLOBAL TEMPORARY TABLE: created and inserted");
                } else {
                    db.execute("CREATE TABLE #session_data (id INT, data VARCHAR(100))");
                    db.execute("INSERT INTO #session_data VALUES (1, 'temp_row')");
                    System.out.println("  #TEMP table: created and inserted");
                }

                Result<Object> select = db.execute("SELECT * FROM session_data");
                System.out.println("  Result: " + select.value());
            }
        }

        store.close();
        System.out.println("\nTemp table demo completed.");
    }
}
