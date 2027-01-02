package ssg.mdb.nosql.bridge;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ssg.mdb.server.InMemoryFragmentStore;
import ssg.pex.nosql.Document;
import ssg.pex.nosql.NoSqlCollection;
import ssg.pex.nosql.dialects.NoSqlDialect;
import ssg.pex.nosql.dialects.cassandra.CassandraDatabase;
import ssg.pex.nosql.dialects.mongodb.MongoDbDatabase;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * In-module smoke tests for {@link NoSqlDialectFactory} /
 * {@link MdbNoSqlDatabase}: engine creation per dialect and the
 * persist → load cycle over a shared {@link InMemoryFragmentStore}.
 * (The full NoSQL feature matrix lives in mdb-nosql-integration.)
 */
class NoSqlDialectFactoryTest {

    private InMemoryFragmentStore store;
    private NoSqlDialectFactory factory;

    @BeforeEach
    void setUp() {
        store = new InMemoryFragmentStore();
        factory = new NoSqlDialectFactory(store, "public");
    }

    @Test
    void createMongoDb_returnsWorkingMongoEngine() {
        MongoDbDatabase mongo = factory.createMongoDb();

        NoSqlCollection coll = mongo.createCollection("users");
        coll.insertOne(Document.of("_id", "m1", "name", "alpha"));
        assertThat(coll.find().toList()).hasSize(1);
        mongo.close();
    }

    @Test
    void createCassandra_returnsWorkingCassandraEngine() {
        CassandraDatabase cass = factory.createCassandra();

        // The Cassandra wrapper is a session/executor facade — the document
        // store is reached through its underlying in-memory database.
        NoSqlCollection coll = cass.underlying().createCollection("users");
        coll.insertOne(Document.of("_id", "c1", "name", "beta"));
        assertThat(coll.find().toList()).hasSize(1);
        cass.close();
    }

    @Test
    void createDatabase_exposesTheUnderlyingMdbDatabase() {
        MdbNoSqlDatabase db = factory.createDatabase(NoSqlDialect.MONGODB);

        assertThat(db.dialect()).isEqualTo(NoSqlDialect.MONGODB);
        assertThat(db.fragmentStore()).isSameAs(store);
        assertThat(db.namespace()).isEqualTo("public");
        assertThat(db.collectionExists("nope")).isFalse();

        db.createCollection("c1");
        assertThat(db.collectionExists("c1")).isTrue();
        assertThat(db.listCollectionNames()).containsExactly("c1");
        db.close();
    }

    @Test
    void persistThenLoad_roundTripsDocumentsThroughTheStore() {
        MdbNoSqlDatabase writer = factory.createDatabase(NoSqlDialect.MONGODB);
        NoSqlCollection coll = writer.createCollection("docs");
        coll.insertOne(Document.of("_id", "p1", "value", 42L));
        coll.insertMany(List.of(
                Document.of("_id", "p2", "value", 43L),
                Document.of("_id", "p3", "value", 44L)));
        writer.persistCollection("docs");
        writer.close();

        // A fresh engine over the same store + namespace sees the persisted data
        MdbNoSqlDatabase reader = factory.createDatabase(NoSqlDialect.MONGODB);
        reader.loadCollection("docs");
        NoSqlCollection loaded = reader.getCollection("docs");
        List<Document> rows = loaded.find().toList();

        assertThat(rows).hasSize(3);
        assertThat(rows)
                .extracting(d -> d.id() + ":" + d.get("value"))
                .contains("p1:42", "p2:43", "p3:44");
        reader.close();
    }

    @Test
    void trackingCollection_exposesTheWrappedTrackingDelegate() {
        MdbNoSqlDatabase db = factory.createDatabase(NoSqlDialect.CASSANDRA);
        db.createCollection("t");

        TrackingNoSqlCollection tracking = db.trackingCollection("t");
        tracking.insertOne(Document.of("_id", "k", "v", 1L));

        assertThat(tracking.modifiedIds()).containsExactly("k");
        db.close();
    }
}
