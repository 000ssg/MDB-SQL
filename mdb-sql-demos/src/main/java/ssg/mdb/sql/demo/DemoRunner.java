package ssg.mdb.sql.demo;

import ssg.mdb.sql.demo.nosql.NoSqlBridgeDemo;
import ssg.mdb.sql.demo.olap.OlapOperationsDemo;
import ssg.mdb.sql.demo.server.PgWireProtocolDemo;
import ssg.mdb.sql.demo.simple.DialectComparisonDemo;
import ssg.mdb.sql.demo.simple.UpsertDemo;
import ssg.mdb.sql.demo.temp.TempTableDemo;

/**
 * Entry point for running all MDB-SQL demos.
 */
public final class DemoRunner {

    private DemoRunner() {}

    public static void runAll() {
        System.out.println("╔══════════════════════════════════════════════════════════╗");
        System.out.println("║          MDB-SQL Demo Suite — v0.2.0                    ║");
        System.out.println("║       SQL Bridge Over MDB Framework                     ║");
        System.out.println("╚══════════════════════════════════════════════════════════╝");
        System.out.println();

        run("Dialect Comparison", DialectComparisonDemo::main);
        run("Upsert Operations", UpsertDemo::main);
        run("PgWire Protocol", PgWireProtocolDemo::main);
        run("OLAP Operations", OlapOperationsDemo::main);
        run("Temp Tables", TempTableDemo::main);
        run("NoSQL Bridge", NoSqlBridgeDemo::main);

        System.out.println();
        System.out.println("All demos completed.");
    }

    public static void run(String name) {
        try {
            switch (name.toLowerCase()) {
                case "dialect" -> DialectComparisonDemo.main(new String[0]);
                case "upsert" -> UpsertDemo.main(new String[0]);
                case "pgwire" -> PgWireProtocolDemo.main(new String[0]);
                case "olap" -> OlapOperationsDemo.main(new String[0]);
                case "temptable" -> TempTableDemo.main(new String[0]);
                case "nosql" -> NoSqlBridgeDemo.main(new String[0]);
                default -> System.out.println("Unknown demo: " + name);
            }
        } catch (Exception e) {
            System.err.println("  ERROR: " + e.getMessage());
        }
    }

    @FunctionalInterface
    private interface MainRunner {
        void run(String[] args) throws Exception;
    }

    private static void run(String name, MainRunner runner) {
        System.out.println("--- " + name + " ---");
        try { runner.run(new String[0]); }
        catch (Exception e) { System.err.println("  ERROR: " + e.getMessage()); }
        System.out.println();
    }

    public static void main(String[] args) {
        if (args.length > 0) run(args[0]);
        else runAll();
    }
}
