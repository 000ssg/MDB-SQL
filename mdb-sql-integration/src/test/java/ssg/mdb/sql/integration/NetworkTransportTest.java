package ssg.mdb.sql.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import ssg.mdb.api.FragmentStore;
import ssg.mdb.api.TableDescriptorStore;
import ssg.mdb.server.FileTableDescriptorStore;
import ssg.mdb.server.InMemoryFragmentStore;
import ssg.mdb.sql.server.BlockingTransport;
import ssg.mdb.sql.server.LegoFlowTransport;
import ssg.mdb.sql.server.MdbSqlServer;
import ssg.mdb.sql.server.MdbSqlServerConfig;
import ssg.mdb.sql.server.NetworkTransport;
import ssg.pex.sql.dialects.DialectDatabase;

import java.io.IOException;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that both {@link BlockingTransport} and {@link LegoFlowTransport}
 * correctly serve PG wire v3 protocol connections using the full MDB-SQL server stack.
 * <p>
 * Each parameterized case starts a fresh server on an ephemeral port, exercises the
 * protocol via {@link MinimalPgClient}, and shuts the server down after the test.
 */
class NetworkTransportTest {

    @TempDir
    Path tempDir;

    private FragmentStore fragmentStore;
    private TableDescriptorStore descriptorStore;
    private MdbSqlServerConfig config;
    private MdbSqlServer server;

    @BeforeEach
    void setup() throws Exception {
        fragmentStore  = new InMemoryFragmentStore();
        descriptorStore = new FileTableDescriptorStore(tempDir);
        config = MdbSqlServerConfig.builder()
                .host("localhost")
                .port(0) // ephemeral
                .fragmentStore(fragmentStore)
                .descriptorStore(descriptorStore)
                .txManager(null)
                .basePath(tempDir)
                .defaultNamespace("public")
                .defaultDialect(DialectDatabase.DialectType.POSTGRESQL)
                .build();
    }

    @AfterEach
    void teardown() {
        if (server != null) server.close();
    }

    static Stream<NetworkTransport> transports() {
        return Stream.of(
                new BlockingTransport("localhost", 0),
                new LegoFlowTransport("localhost", 0)
        );
    }

    // -------------------------------------------------------------------------
    // Startup handshake
    // -------------------------------------------------------------------------

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("transports")
    void testStartupHandshake(NetworkTransport transport) throws Exception {
        // Given
        server = MdbSqlServer.start(config, transport);
        int port = server.port();

        // When / Then
        try (MinimalPgClient client = new MinimalPgClient("localhost", port)) {
            client.connect(); // should not throw
        }

        assertThat(transport.isRunning()).isTrue();
    }

    // -------------------------------------------------------------------------
    // SELECT 1+1 via simple query
    // -------------------------------------------------------------------------

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("transports")
    void testSimpleSelectFromTable(NetworkTransport transport) throws Exception {
        // Given
        server = MdbSqlServer.start(config, transport);

        // When
        try (MinimalPgClient client = new MinimalPgClient("localhost", server.port())) {
            client.connect();
            client.query("CREATE TABLE arith_test (val INTEGER)");
            client.query("INSERT INTO arith_test VALUES (42)");
            MinimalPgClient.QueryResult result = client.query("SELECT val FROM arith_test");

            // Then
            assertThat(result.rows()).hasSize(1);
            assertThat(result.rows().get(0).get(0)).isEqualTo("42");
        }
    }

    // -------------------------------------------------------------------------
    // DDL + DML round-trip
    // -------------------------------------------------------------------------

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("transports")
    void testDdlAndDmlRoundTrip(NetworkTransport transport) throws Exception {
        // Given
        server = MdbSqlServer.start(config, transport);

        try (MinimalPgClient client = new MinimalPgClient("localhost", server.port())) {
            client.connect();

            // When — DDL
            client.query("CREATE TABLE transport_test (id INTEGER, name VARCHAR(100))");

            // When — DML insert
            client.query("INSERT INTO transport_test VALUES (1, 'Alice')");
            client.query("INSERT INTO transport_test VALUES (2, 'Bob')");

            // When — SELECT
            MinimalPgClient.QueryResult result =
                    client.query("SELECT id, name FROM transport_test ORDER BY id");

            // Then
            assertThat(result.columns()).containsExactly("id", "name");
            assertThat(result.rows()).hasSize(2);
            assertThat(result.rows().get(0)).containsExactly("1", "Alice");
            assertThat(result.rows().get(1)).containsExactly("2", "Bob");
        }
    }

    // -------------------------------------------------------------------------
    // Multiple sequential queries on the same connection
    // -------------------------------------------------------------------------

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("transports")
    void testMultipleSequentialQueries(NetworkTransport transport) throws Exception {
        // Given
        server = MdbSqlServer.start(config, transport);

        try (MinimalPgClient client = new MinimalPgClient("localhost", server.port())) {
            client.connect();

            client.query("CREATE TABLE seq_test (n INTEGER)");
            for (int i = 1; i <= 5; i++) {
                client.query("INSERT INTO seq_test VALUES (" + i + ")");
            }

            MinimalPgClient.QueryResult result =
                    client.query("SELECT n FROM seq_test ORDER BY n");

            // Then — 5 rows
            assertThat(result.rows()).hasSize(5);
            for (int i = 0; i < 5; i++) {
                assertThat(result.rows().get(i).get(0)).isEqualTo(String.valueOf(i + 1));
            }
        }
    }

    // -------------------------------------------------------------------------
    // Transport-specific: port delegation and isRunning
    // -------------------------------------------------------------------------

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("transports")
    void testTransportPortAndRunningState(NetworkTransport transport) throws Exception {
        // Before start: not running
        assertThat(transport.isRunning()).isFalse();

        // When
        server = MdbSqlServer.start(config, transport);

        // Then: running, port is valid
        assertThat(transport.isRunning()).isTrue();
        assertThat(transport.port()).isGreaterThan(0);
        assertThat(server.port()).isEqualTo(transport.port());

        // When: stop
        server.stop();
        assertThat(transport.isRunning()).isFalse();
        server = null; // prevent double-stop in @AfterEach
    }

    // -------------------------------------------------------------------------
    // Error query returns error response (not crash)
    // -------------------------------------------------------------------------

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("transports")
    void testInvalidSqlReturnsError(NetworkTransport transport) throws Exception {
        // Given
        server = MdbSqlServer.start(config, transport);

        try (MinimalPgClient client = new MinimalPgClient("localhost", server.port())) {
            client.connect();

            // When / Then: invalid SQL should throw IOException wrapping the backend error
            org.junit.jupiter.api.Assertions.assertThrows(IOException.class,
                    () -> client.query("SELECT * FROM no_such_table_xyz"));

            // Server should still accept a good query after an error
            client.query("CREATE TABLE recovery_test (n INTEGER)");
            client.query("INSERT INTO recovery_test VALUES (42)");
            MinimalPgClient.QueryResult result = client.query("SELECT n FROM recovery_test");
            assertThat(result.rows().get(0).get(0)).isEqualTo("42");
        }
    }
}
