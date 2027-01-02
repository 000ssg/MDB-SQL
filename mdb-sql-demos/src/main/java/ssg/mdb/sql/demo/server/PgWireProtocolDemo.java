package ssg.mdb.sql.demo.server;

import ssg.mdb.api.FragmentStore;
import ssg.mdb.api.TableDescriptorStore;
import ssg.mdb.server.InMemoryFragmentStore;
import ssg.mdb.server.FileTableDescriptorStore;
import ssg.mdb.sql.server.MdbSqlServer;
import ssg.mdb.sql.bridge.DialectEngineFactory;
import ssg.mdb.sql.server.MdbSqlServerConfig;
import ssg.pex.result.Result;
import ssg.pex.sql.dialects.DialectDatabase;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Demonstrates the MDB-SQL PostgreSQL wire protocol server alongside
 * direct SQL execution via DialectEngineFactory.
 */
public final class PgWireProtocolDemo {

    private PgWireProtocolDemo() {}

    public static void main(String[] args) throws Exception {
        System.out.println("--- MDB-SQL PostgreSQL Wire Protocol Demo ---");

        var store = new InMemoryFragmentStore();
        var descriptors = new FileTableDescriptorStore(Files.createTempDirectory("mdb-desc-store-"));
        Path basePath = Files.createTempDirectory("mdb-pgwire-demo-");
        String namespace = "pgwire";

        System.out.println("\n--- Server Configuration ---");
        System.out.println("  Host: localhost");
        System.out.println("  Port: 0 (random available port)");
        System.out.println("  Dialect: PostgreSQL");
        System.out.println("  Namespace: " + namespace);
        System.out.println("  Transport: PostgreSQL wire protocol v3");

        var config = MdbSqlServerConfig.builder()
                .host("localhost")
                .port(0)
                .defaultDialect(DialectDatabase.DialectType.POSTGRESQL)
                .fragmentStore(store)
                .descriptorStore(descriptors)
                .txManager(null)
                .basePath(basePath)
                .build();

        // Start server (accepts PgWire connections on a random ephemeral port)
        var server = MdbSqlServer.start(config);
        int port = server.port();
        System.out.println("\n✓ Server started on port " + port);
        System.out.println("  (In production, clients would connect via PgWire protocol)");

        // Demonstrate direct SQL execution through DialectEngineFactory
        // (equivalent to what a PgWire session would do internally)
        try (var db = DialectEngineFactory.oltp(
                store, descriptors, null, basePath, namespace, "",
                DialectDatabase.DialectType.POSTGRESQL)) {

            db.execute("CREATE TABLE orders (id INT, customer VARCHAR(100), amount DOUBLE)");
            System.out.println("✓ Created table 'orders'");

            db.execute("INSERT INTO orders VALUES (1, 'Alice', 99.99)");
            db.execute("INSERT INTO orders VALUES (2, 'Bob', 149.50)");
            System.out.println("✓ Inserted 2 orders");

            Result<Object> result = db.execute("SELECT * FROM orders WHERE amount > 100");
            System.out.println("✓ Query (amount > 100): " + result.value());

            Result<Object> aggResult = db.execute(
                "SELECT COUNT(*), SUM(amount) FROM orders GROUP BY customer");
            System.out.println("✓ Aggregation (count/sum): " + aggResult.value());

            Result<Object> sortedResult = db.execute(
                "SELECT * FROM orders ORDER BY amount DESC");
            System.out.println("✓ Sorted query: " + sortedResult.value());
        }

        server.close();
        store.close();
        System.out.println("\n✓ PgWire protocol demo completed.");
    }
}
