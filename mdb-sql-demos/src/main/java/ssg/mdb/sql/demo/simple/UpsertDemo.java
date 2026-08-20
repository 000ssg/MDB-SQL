package ssg.mdb.sql.demo.simple;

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
 * Demonstrates upsert patterns across all four SQL dialects:
 * ON CONFLICT (PostgreSQL), ON DUPLICATE KEY UPDATE (MySQL),
 * MERGE INTO (Oracle), and UPDATE+INSERT (MSSQL workaround).
 */
public final class UpsertDemo {

    private UpsertDemo() {}

    public static void main(String[] args) throws Exception {
        System.out.println("--- MDB-SQL Upsert Demo ---");

        var store = new InMemoryFragmentStore();
        var descriptors = new FileTableDescriptorStore(Files.createTempDirectory("mdb-desc-store-"));
        Path basePath = Files.createTempDirectory("mdb-upsert-demo-");
        String namespace = "upsert";

        // ── PostgreSQL: ON CONFLICT DO NOTHING ──
        System.out.println("\n--- PostgreSQL: ON CONFLICT DO NOTHING ──");
        var ns1 = namespace + "_pg";
        try (var db = DialectEngineFactory.oltp(
                store, descriptors, null, basePath, ns1, "",
                DialectDatabase.DialectType.POSTGRESQL)) {
            db.execute("CREATE TABLE products (id INT PRIMARY KEY, name VARCHAR(100), price DOUBLE)");
            db.execute("INSERT INTO products VALUES (1, 'Widget', 10.00)");
            System.out.println("  Initial: INSERT (1, 'Widget', 10.00)");

            try {
                db.execute("INSERT INTO products VALUES (1, 'Widget Pro', 15.00) ON CONFLICT (id) DO NOTHING");
                System.out.println("  Upsert (DO NOTHING): row skipped (id=1 exists)");
            } catch (Exception e) {
                System.out.println("  Upsert: " + e.getMessage());
            }

            Result<Object> select = db.execute("SELECT * FROM products");
            System.out.println("  Result: " + select.value());
        }

        // ── MySQL: ON DUPLICATE KEY UPDATE ──
        System.out.println("\n--- MySQL: ON DUPLICATE KEY UPDATE ──");
        var ns2 = namespace + "_mysql";
        try (var db = DialectEngineFactory.oltp(
                store, descriptors, null, basePath, ns2, "",
                DialectDatabase.DialectType.MYSQL)) {
            db.execute("CREATE TABLE products (id INT PRIMARY KEY, name VARCHAR(100), price DOUBLE)");
            db.execute("INSERT INTO products VALUES (1, 'Gadget', 20.00)");
            System.out.println("  Initial: INSERT (1, 'Gadget', 20.00)");

            try {
                db.execute("INSERT INTO products VALUES (1, 'Gadget Pro', 30.00) ON DUPLICATE KEY UPDATE name = 'Gadget Pro', price = 30.00");
                System.out.println("  Upsert: ON DUPLICATE KEY UPDATE applied");
            } catch (Exception e) {
                System.out.println("  Upsert: " + e.getMessage());
            }

            Result<Object> select = db.execute("SELECT * FROM products");
            System.out.println("  Result: " + select.value());
        }

        // ── Oracle: MERGE INTO ──
        System.out.println("\n--- Oracle: MERGE INTO ──");
        var ns3 = namespace + "_oracle";
        try (var db = DialectEngineFactory.oltp(
                store, descriptors, null, basePath, ns3, "",
                DialectDatabase.DialectType.ORACLE)) {
            db.execute("CREATE TABLE products (id INT, name VARCHAR(100), price DOUBLE)");
            db.execute("INSERT INTO products VALUES (1, 'Doohickey', 5.00)");
            System.out.println("  Initial: INSERT (1, 'Doohickey', 5.00)");

            try {
                db.execute("MERGE INTO products p USING (SELECT 1 AS id, 'Doohickey Pro' AS name, 8.00 AS price FROM DUAL) s "
                        + "ON (p.id = s.id) WHEN MATCHED THEN UPDATE SET p.name = s.name, p.price = s.price "
                        + "WHEN NOT MATCHED THEN INSERT VALUES (s.id, s.name, s.price)");
                System.out.println("  MERGE INTO — syntax accepted");
                System.out.println("  Note: UPDATE branch may not apply changes (best-effort)");
            } catch (Exception e) {
                System.out.println("  MERGE INTO: " + e.getMessage());
            }

            Result<Object> select = db.execute("SELECT * FROM products");
            System.out.println("  Result: " + select.value());
        }

        // ── MSSQL: UPDATE + INSERT workaround ──
        System.out.println("\n--- MSSQL: UPDATE + INSERT workaround ──");
        var ns4 = namespace + "_mssql";
        try (var db = DialectEngineFactory.oltp(
                store, descriptors, null, basePath, ns4, "",
                DialectDatabase.DialectType.MSSQL)) {
            db.execute("CREATE TABLE products (id INT, name VARCHAR(100), price DOUBLE)");
            db.execute("INSERT INTO products VALUES (1, 'Thingamajig', 12.00)");
            System.out.println("  Initial: INSERT (1, 'Thingamajig', 12.00)");

            db.execute("UPDATE products SET name = 'Thingamajig Pro', price = 18.00 WHERE id = 1");
            db.execute("INSERT INTO products SELECT 1, 'Thingamajig Pro', 18.00 WHERE NOT EXISTS (SELECT 1 FROM products WHERE id = 1)");
            System.out.println("  UPDATE + INSERT: workaround for MERGE parse error");

            Result<Object> select = db.execute("SELECT * FROM products");
            System.out.println("  Result: " + select.value());
        }

        store.close();
        System.out.println("\nUpsert demo completed.");
    }
}
