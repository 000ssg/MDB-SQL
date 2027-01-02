package ssg.mdb.sql.demo.simple;

import ssg.mdb.api.FragmentStore;
import ssg.mdb.api.TableDescriptorStore;
import ssg.mdb.server.InMemoryFragmentStore;
import ssg.mdb.server.FileTableDescriptorStore;
import ssg.mdb.sql.bridge.DialectEngineFactory;
import ssg.mdb.sql.bridge.MdbDialectDatabase;
import ssg.pex.result.Result;
import ssg.pex.sql.dialects.DialectDatabase;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Demonstrates the same DDL/DML across PostgreSQL, MySQL, Oracle, and MSSQL dialects.
 */
public final class DialectComparisonDemo {

    private DialectComparisonDemo() {}

    public static void main(String[] args) throws Exception {
        System.out.println("--- MDB-SQL Dialect Comparison Demo ---");

        var store = new InMemoryFragmentStore();
        var descriptors = new FileTableDescriptorStore(Files.createTempDirectory("mdb-desc-store-"));
        Path basePath = Files.createTempDirectory("mdb-dialect-demo-");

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

            var ns = "dialect_" + name.toLowerCase();
            try (var db = DialectEngineFactory.oltp(
                    store, descriptors, null, basePath, ns, "", type)) {

                Result<Object> createResult = db.execute("CREATE TABLE items (id INT, name VARCHAR(100), price DOUBLE)");
                System.out.println("  CREATE TABLE: " + createResult.value());

                Result<Object> insertResult = db.execute("INSERT INTO items VALUES (1, 'Widget', 15.99)");
                System.out.println("  INSERT: " + insertResult.value());

                Result<Object> selectResult = db.execute("SELECT * FROM items WHERE id = 1");
                System.out.println("  SELECT: " + selectResult.value());

                if (name.equals("PostgreSQL")) {
                    db.execute("INSERT INTO items VALUES (2, 'Gadget', 24.99) ON CONFLICT (id) DO NOTHING");
                    System.out.println("  ON CONFLICT DO NOTHING — supported");
                } else if (name.equals("MySQL")) {
                    db.execute("INSERT INTO items VALUES (2, 'Gadget', 24.99) ON DUPLICATE KEY UPDATE name = VALUES(name)");
                    System.out.println("  ON DUPLICATE KEY UPDATE — supported");
                } else if (name.equals("Oracle")) {
                    db.execute("MERGE INTO items i USING (SELECT 2 AS id, 'Gadget' AS name, 24.99 AS price FROM dual) s ON (i.id = s.id) WHEN MATCHED THEN UPDATE SET i.name = s.name WHEN NOT MATCHED THEN INSERT VALUES (s.id, s.name, s.price)");
                    System.out.println("  MERGE INTO — best-effort");
                } else {
                    db.execute("UPDATE items SET name = 'Gadget', price = 24.99 WHERE id = 2");
                    db.execute("INSERT INTO items SELECT 2, 'Gadget', 24.99 WHERE NOT EXISTS (SELECT 1 FROM items WHERE id = 2)");
                    System.out.println("  UPDATE + INSERT workaround — MERGE parse error");
                }

                Result<Object> finalResult = db.execute("SELECT * FROM items");
                System.out.println("  Final result: " + finalResult.value());
            }
        }

        store.close();
        System.out.println("\nDialect comparison demo completed.");
    }
}
