package ssg.mdb.sql.demo.nosql;

import ssg.mdb.api.FragmentStore;
import ssg.mdb.server.InMemoryFragmentStore;
import ssg.mdb.nosql.bridge.NoSqlDialectFactory;
import ssg.pex.nosql.Document;
import ssg.pex.nosql.FindResult;
import ssg.pex.nosql.NoSqlCollection;
import ssg.pex.nosql.WriteResult;

import java.util.List;
import java.util.Map;

/**
 * Demonstrates the MDB NoSQL bridge: running MongoDB-style queries over MDB storage.
 */
public final class NoSqlBridgeDemo {

    private NoSqlBridgeDemo() {}

    public static void main(String[] args) throws Exception {
        System.out.println("--- MDB-SQL NoSQL Bridge Demo ---");

        var store = new InMemoryFragmentStore();
        var factory = new NoSqlDialectFactory(store, "nosql_demo");
        var mongo = factory.createMongoDb();

        NoSqlCollection users = mongo.getCollection("users");
        WriteResult r1 = users.insertOne(
            new Document(Map.of("name", "Alice", "age", 30, "city", "Helsinki")));
        WriteResult r2 = users.insertOne(
            new Document(Map.of("name", "Bob", "age", 25, "city", "Espoo")));
        WriteResult r3 = users.insertOne(
            new Document(Map.of("name", "Charlie", "age", 35, "city", "Helsinki")));
        System.out.println("  Inserted 3 users into 'users' collection");
        System.out.println("  Write results: " + r1 + "/" + r2 + "/" + r3);

        FindResult allResult = users.find();
        List<Document> allDocs = allResult.toList();
        System.out.println("  find {} — count: " + allDocs.size() + " documents");
        for (var doc : allDocs) {
            System.out.println("    " + doc);
        }

        FindResult helsinkiResult = users.find(
            new Document(Map.of("city", "Helsinki")));
        System.out.println("  find {city: 'Helsinki'} — count: " + helsinkiResult.count() + " documents");

        FindResult adultsResult = users.find(
            new Document(Map.of("age", new Document(Map.of("$gte", 30)))));
        System.out.println("  find {age: {$gte: 30}} — count: " + adultsResult.count() + " documents");
        for (var doc : adultsResult.toList()) {
            System.out.println("    " + doc);
        }

        System.out.println("  users.count() = " + users.count());

        var cities = users.distinct("city");
        System.out.println("  distinct(city): " + cities);

        store.close();
        System.out.println("\nNoSQL bridge demo completed.");
    }
}
