package ssg.mdb.nosql.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import ssg.mdb.nosql.bridge.MdbNoSqlDatabase;
import ssg.mdb.server.InMemoryFragmentStore;
import ssg.pex.nosql.dialects.NoSqlDialect;

/**
 * Base class for MDB NoSQL integration tests.
 *
 * <p>Sets up a fresh {@link MdbNoSqlDatabase} backed by an {@link InMemoryFragmentStore}
 * before each test and closes it afterwards.
 */
abstract class NoSqlIntegrationTestBase {

    protected InMemoryFragmentStore fragmentStore;
    protected MdbNoSqlDatabase db;

    @BeforeEach
    void setUp() {
        fragmentStore = new InMemoryFragmentStore();
        db = new MdbNoSqlDatabase(fragmentStore, "public", NoSqlDialect.MONGODB);
    }

    @AfterEach
    void tearDown() {
        if (db != null) db.close();
        if (fragmentStore != null) {
            try { fragmentStore.close(); } catch (Exception ignored) {}
        }
    }
}
