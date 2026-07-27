package ssg.mdb.sql.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import ssg.mdb.api.FragmentStore;
import ssg.mdb.api.TableDescriptorStore;
import ssg.mdb.server.FileTableDescriptorStore;
import ssg.mdb.server.InMemoryFragmentStore;
import ssg.mdb.sql.bridge.DialectEngineFactory;
import ssg.mdb.sql.bridge.MdbDialectDatabase;
import ssg.pex.result.Result;
import ssg.pex.sql.dbms.result.DmlResult;
import ssg.pex.sql.dbms.result.QueryResult;
import ssg.pex.sql.dialects.DialectDatabase;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

abstract class IntegrationTestBase {

    @TempDir
    Path tempDir;

    protected FragmentStore fragmentStore;
    protected TableDescriptorStore descriptorStore;
    protected MdbDialectDatabase dialectDb;

    @BeforeEach
    void setupEngine() throws Exception {
        fragmentStore = new InMemoryFragmentStore();
        descriptorStore = new FileTableDescriptorStore(tempDir);
        dialectDb = DialectEngineFactory.oltp(
                fragmentStore, descriptorStore, null, tempDir, "public",
                DialectDatabase.DialectType.POSTGRESQL);
    }

    @AfterEach
    void tearDownEngine() throws Exception {
        if (dialectDb != null) dialectDb.close();
    }

    /** Execute a SELECT — asserts success and returns QueryResult. */
    protected QueryResult execute(String sql) {
        Result<Object> result = dialectDb.execute(sql);
        assertThat(result.isSuccess())
                .as("SQL should succeed: %s\nError: %s", sql,
                        result.isFailure() ? result.error() : null)
                .isTrue();
        Object val = result.value();
        if (val instanceof QueryResult qr) return qr;
        return new QueryResult(java.util.List.of(), java.util.List.of(), 0L);
    }

    /** Execute a DML/DDL statement — asserts success. */
    protected void executeUpdate(String sql) {
        Result<Object> result = dialectDb.execute(sql);
        assertThat(result.isSuccess())
                .as("SQL should succeed: %s\nError: %s", sql,
                        result.isFailure() ? result.error() : null)
                .isTrue();
    }

    /** Build an MdbDialectDatabase for a given dialect sharing the same in-memory schema. */
    protected MdbDialectDatabase dialectFor(DialectDatabase.DialectType dialect) {
        return new MdbDialectDatabase(dialectDb.mdbDatabase(), dialect);
    }
}
