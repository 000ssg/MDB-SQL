package ssg.mdb.sql.demo.olap;

import ssg.mdb.api.FragmentStore;
import ssg.mdb.api.TableDescriptorStore;
import ssg.mdb.server.InMemoryFragmentStore;
import ssg.mdb.server.FileTableDescriptorStore;
import ssg.mdb.sql.bridge.DialectEngineFactory;
import ssg.pex.result.Result;
import ssg.pex.sql.dbms.result.QueryResult;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Demonstrates OLAP operations over MDB-SQL:
 * window functions, CTEs, and ROLLUP — available via OlapMdbDatabase.
 */
public final class OlapOperationsDemo {

    private OlapOperationsDemo() {}

    public static void main(String[] args) throws Exception {
        System.out.println("--- MDB-SQL OLAP Operations Demo ---");

        var store = new InMemoryFragmentStore();
        var descriptors = new FileTableDescriptorStore(Files.createTempDirectory("mdb-desc-store-"));
        Path basePath = Files.createTempDirectory("mdb-olap-demo-");
        var ns = "olap_demo";

        try (var db = DialectEngineFactory.olap(
                store, descriptors, null, basePath, ns)) {

            db.execute("CREATE TABLE sales (region VARCHAR(50), product VARCHAR(50), amount DOUBLE)");
            db.execute("INSERT INTO sales VALUES ('North', 'Widget', 100.0)");
            db.execute("INSERT INTO sales VALUES ('North', 'Gadget', 200.0)");
            db.execute("INSERT INTO sales VALUES ('South', 'Widget', 150.0)");
            db.execute("INSERT INTO sales VALUES ('South', 'Gadget', 250.0)");
            System.out.println("  Created and populated 'sales' table");

            Result<QueryResult> windowResult = db.executeOlap(
                "SELECT region, product, amount, "
                + "ROW_NUMBER() OVER (PARTITION BY region ORDER BY amount DESC) as rn "
                + "FROM sales");
            System.out.println("  Window function (ROW_NUMBER): " + windowResult.value());

            Result<QueryResult> cteResult = db.executeOlap(
                "WITH regional_totals AS ("
                + "  SELECT region, SUM(amount) as total FROM sales GROUP BY region"
                + ") "
                + "SELECT * FROM regional_totals ORDER BY total DESC");
            System.out.println("  CTE (regional totals): " + cteResult.value());

            Result<QueryResult> rollupResult = db.executeOlap(
                "SELECT region, product, SUM(amount) as total "
                + "FROM sales GROUP BY ROLLUP (region, product)");
            System.out.println("  ROLLUP aggregation: " + rollupResult.value());
        }

        store.close();
        System.out.println("\nOLAP operations demo completed.");
    }
}
