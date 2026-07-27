package ssg.mdb.nosql.bridge;

import ssg.mdb.api.FragmentStore;
import ssg.pex.nosql.dialects.NoSqlDialect;
import ssg.pex.nosql.dialects.cassandra.CassandraDatabase;
import ssg.pex.nosql.dialects.mongodb.MongoDbDatabase;

/**
 * Factory for creating MDB-backed NoSQL dialect databases.
 *
 * <p>All databases created by the same factory share the same underlying
 * {@link FragmentStore} and MDB namespace, but each has its own in-memory engine.
 *
 * <p>Usage:
 * <pre>{@code
 * var factory = new NoSqlDialectFactory(fragmentStore, "public");
 * MongoDbDatabase mongo = factory.createMongoDb();
 * CassandraDatabase cassandra = factory.createCassandra();
 * }</pre>
 */
public final class NoSqlDialectFactory {

    private final FragmentStore fragmentStore;
    private final String namespace;

    /**
     * Creates a factory backed by the given fragment store and namespace.
     *
     * @param fragmentStore MDB persistence layer
     * @param namespace     MDB namespace to store all collections under
     */
    public NoSqlDialectFactory(FragmentStore fragmentStore, String namespace) {
        this.fragmentStore = fragmentStore;
        this.namespace = namespace;
    }

    /**
     * Creates a new {@link MdbNoSqlDatabase} configured for the MongoDB dialect,
     * and returns it as a {@link MongoDbDatabase}.
     */
    public MongoDbDatabase createMongoDb() {
        MdbNoSqlDatabase db = createDatabase(NoSqlDialect.MONGODB);
        return db.asMongoDb();
    }

    /**
     * Creates a new {@link MdbNoSqlDatabase} configured for the Cassandra dialect,
     * and returns it as a {@link CassandraDatabase}.
     */
    public CassandraDatabase createCassandra() {
        MdbNoSqlDatabase db = createDatabase(NoSqlDialect.CASSANDRA);
        return db.asCassandra();
    }

    /**
     * Creates a new {@link MdbNoSqlDatabase} for the given dialect.
     *
     * @param dialect MONGODB or CASSANDRA
     * @return a fresh MDB-backed NoSQL database
     */
    public MdbNoSqlDatabase createDatabase(NoSqlDialect dialect) {
        return new MdbNoSqlDatabase(fragmentStore, namespace, dialect);
    }
}
