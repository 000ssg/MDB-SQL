package ssg.mdb.nosql.bridge;

import ssg.mdb.api.Fragment;
import ssg.mdb.api.FragmentId;
import ssg.mdb.api.FragmentStore;
import ssg.mdb.api.MdbException;
import ssg.pex.nosql.Document;
import ssg.pex.nosql.FindResult;
import ssg.pex.nosql.InMemoryNoSqlDatabase;
import ssg.pex.nosql.NoSqlCollection;
import ssg.pex.nosql.NoSqlDatabase;
import ssg.pex.nosql.dialects.NoSqlDialect;
import ssg.pex.nosql.dialects.cassandra.CassandraDatabase;
import ssg.pex.nosql.dialects.mongodb.MongoDbDatabase;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Top-level NoSQL database backed by an MDB {@link FragmentStore}.
 *
 * <p>Documents are stored in MDB fragments using a simple binary format:
 * each collection maps to one or more fragments under the namespace
 * {@code "<namespace>/nosql/<collectionName>/_data/<fragId>"}.
 *
 * <p>An {@link InMemoryNoSqlDatabase} serves as the in-memory query engine.
 * On startup, call {@link #loadCollection(String)} to populate the in-memory
 * engine from MDB. On commit, call {@link #persistCollection(String)} or
 * {@link #commitAll()} to flush changes back to MDB.
 */
public final class MdbNoSqlDatabase implements NoSqlDatabase {

    private static final System.Logger log = System.getLogger(MdbNoSqlDatabase.class.getName());

    /** Fragment column name used for the serialized document payload. */
    static final String DATA_COLUMN = "_data";

    private final FragmentStore fragmentStore;
    private final String namespace;
    private final NoSqlDialect dialect;
    private final InMemoryNoSqlDatabase inMemory;

    /** Tracking wrappers keyed by collection name. */
    private final Map<String, TrackingNoSqlCollection> trackingCollections = new ConcurrentHashMap<>();

    /**
     * Creates a new MDB-backed NoSQL database.
     *
     * @param fragmentStore MDB fragment store for persistence
     * @param namespace     MDB namespace to store data under (e.g. {@code "public"})
     * @param dialect       the NoSQL dialect (MONGODB or CASSANDRA)
     */
    public MdbNoSqlDatabase(FragmentStore fragmentStore, String namespace, NoSqlDialect dialect) {
        this.fragmentStore = fragmentStore;
        this.namespace = namespace;
        this.dialect = dialect;
        this.inMemory = new InMemoryNoSqlDatabase();
    }

    // ── NoSqlDatabase interface ────────────────────────────────────────────────

    /**
     * Returns a {@link TrackingNoSqlCollection} for the given name.
     * The collection is created implicitly in the in-memory engine if it does not exist.
     */
    @Override
    public NoSqlCollection getCollection(String name) {
        return trackingCollections.computeIfAbsent(name, n -> {
            NoSqlCollection inner = inMemory.getCollection(n);
            return new TrackingNoSqlCollection(inner);
        });
    }

    @Override
    public NoSqlCollection createCollection(String name) {
        if (inMemory.collectionExists(name)) {
            return getCollection(name);
        }
        NoSqlCollection inner = inMemory.createCollection(name);
        TrackingNoSqlCollection tracking = new TrackingNoSqlCollection(inner);
        trackingCollections.put(name, tracking);
        return tracking;
    }

    @Override
    public boolean collectionExists(String name) {
        return inMemory.collectionExists(name);
    }

    @Override
    public void dropCollection(String name) {
        trackingCollections.remove(name);
        inMemory.dropCollection(name);
    }

    @Override
    public List<String> listCollectionNames() {
        return inMemory.listCollectionNames();
    }

    @Override
    public void drop() {
        trackingCollections.clear();
        inMemory.drop();
    }

    @Override
    public void close() {
        drop();
    }

    // ── Persistence ───────────────────────────────────────────────────────────

    /**
     * Serializes all documents in the named collection to an MDB fragment and saves it.
     *
     * <p>Fragment key: {@code snapshot="" / namespace / table="nosql_<name>" / column="_data" / fragmentId=0}.
     *
     * @param name collection name
     */
    public void persistCollection(String name) {
        NoSqlCollection col = getCollection(name);
        FindResult all = col.find();
        List<Document> docs = all.toList();

        byte[] bytes = MdbCollectionSerializer.serialize(docs);

        String tableName = tableNameFor(name);
        FragmentId fid = new FragmentId("", namespace, tableName, DATA_COLUMN, 0L);
        Fragment fragment = Fragment.uncompressed(fid, bytes);
        try {
            fragmentStore.save(fragment);
            TrackingNoSqlCollection tracking = trackingCollections.get(name);
            if (tracking != null) {
                tracking.clearModifiedTracking();
            }
            log.log(System.Logger.Level.DEBUG, "Persisted collection={0} docs={1} bytes={2}", name, docs.size(), bytes.length);
        } catch (MdbException e) {
            throw new RuntimeException("Failed to persist NoSQL collection '" + name + "'", e);
        }
    }

    /**
     * Loads the named collection from MDB into the in-memory engine.
     * Overwrites any existing in-memory documents in this collection.
     *
     * @param name collection name
     */
    public void loadCollection(String name) {
        String tableName = tableNameFor(name);
        FragmentId fid = new FragmentId("", namespace, tableName, DATA_COLUMN, 0L);
        try {
            if (!fragmentStore.exists(fid)) {
                log.log(System.Logger.Level.DEBUG, "Collection {0} not found in MDB (no fragment) — starting empty", name);
                return;
            }
            Fragment fragment = fragmentStore.load(fid);
            if (fragment == null) return;

            List<Document> docs = MdbCollectionSerializer.deserialize(fragment.data());

            // Replace in-memory collection
            inMemory.dropCollection(name);
            trackingCollections.remove(name);

            NoSqlCollection inner = inMemory.getCollection(name);
            if (!docs.isEmpty()) {
                inner.insertMany(docs);
            }
            TrackingNoSqlCollection tracking = new TrackingNoSqlCollection(inner);
            trackingCollections.put(name, tracking);
            log.log(System.Logger.Level.DEBUG, "Loaded collection={0} docs={1}", name, docs.size());
        } catch (MdbException e) {
            throw new RuntimeException("Failed to load NoSQL collection '" + name + "'", e);
        }
    }

    /**
     * Persists all collections that have pending modifications.
     */
    public void commitAll() {
        // Persist all known collections (both modified and unmodified — ensures all are written on first commit)
        for (String name : new ArrayList<>(listCollectionNames())) {
            persistCollection(name);
        }
        // Also handle tracking collections that may not be in listCollectionNames yet
        for (String name : new ArrayList<>(trackingCollections.keySet())) {
            if (!inMemory.collectionExists(name)) continue;
            // Already persisted above
        }
    }

    // ── Dialect wrappers ──────────────────────────────────────────────────────

    /**
     * Returns a {@link MongoDbDatabase} backed by this MDB-persisted in-memory engine.
     */
    public MongoDbDatabase asMongoDb() {
        return new MongoDbDatabase(inMemory);
    }

    /**
     * Returns a {@link CassandraDatabase} backed by this MDB-persisted in-memory engine.
     */
    public CassandraDatabase asCassandra() {
        return new CassandraDatabase(inMemory);
    }

    // ── Accessors ─────────────────────────────────────────────────────────────

    /** Returns the underlying in-memory database. */
    public InMemoryNoSqlDatabase inMemory() {
        return inMemory;
    }

    /** Returns the MDB namespace this database stores data under. */
    public String namespace() {
        return namespace;
    }

    /** Returns the dialect this database was configured with. */
    public NoSqlDialect dialect() {
        return dialect;
    }

    /** Returns the fragment store used for persistence. */
    public FragmentStore fragmentStore() {
        return fragmentStore;
    }

    /** Returns the tracking collection wrapper for the given collection name, or null. */
    public TrackingNoSqlCollection trackingCollection(String name) {
        return trackingCollections.get(name);
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    /**
     * Converts a collection name to an MDB table name.
     * Uses a "nosql_" prefix to avoid clashes with SQL tables in the same namespace.
     */
    static String tableNameFor(String collectionName) {
        return "nosql_" + collectionName;
    }
}
