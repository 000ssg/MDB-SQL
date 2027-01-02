package ssg.mdb.sql.bridge;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ssg.mdb.api.ColumnDescriptor;
import ssg.mdb.api.ColumnType;
import ssg.mdb.api.TableDescriptor;
import ssg.mdb.api.TableDescriptorStore;
import ssg.mdb.server.FileTableDescriptorStore;
import ssg.mdb.server.InMemoryFragmentStore;
import ssg.mdb.sql.core.DefaultSqlTypeRegistry;
import ssg.mdb.sql.core.MdbSchemaEditor;
import ssg.mdb.sql.core.MdbSchemaView;
import ssg.mdb.sql.api.RowStore;
import ssg.mdb.sql.api.SchemaEditor;
import ssg.mdb.sql.api.SchemaView;
import ssg.mdb.sql.core.ColumnStoreRowStore;
import ssg.pex.sql.ast.SqlSupport;
import ssg.pex.sql.dbms.Column;
import ssg.pex.sql.dbms.Schema;
import ssg.pex.sql.dbms.Table;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Unit tests for {@link MdbDdlBridge} — the MDB schema-change → PEX schema
 * relay. The bridge has no production callers yet (registered with a
 * {@code SchemaChangePublisher} in a deployment); these tests pin its
 * contract for both directions: external DDL notifications
 * ({@code onTable*}/{@code onColumn*}) and after-DDL reconciliation
 * ({@code interceptDdlResult}).
 */
class MdbDdlBridgeTest {

    private static final String SNAPSHOT = "";
    private static final String NS = "public";

    @TempDir
    Path tempDir;

    private InMemoryFragmentStore store;
    private TableDescriptorStore descriptors;
    private RowStore rowStore;
    private SchemaView schemaView;
    private SchemaEditor schemaEditor;
    private Schema pexSchema;
    private MdbDdlBridge bridge;

    @BeforeEach
    void setUp() {
        store = new InMemoryFragmentStore();
        descriptors = new FileTableDescriptorStore(tempDir);
        rowStore = new ColumnStoreRowStore(store, descriptors);
        schemaView = new MdbSchemaView(descriptors, tempDir);
        schemaEditor = new MdbSchemaEditor(descriptors, store);
        pexSchema = new Schema(NS);
        bridge = new MdbDdlBridge(pexSchema, rowStore, schemaView, schemaEditor, SNAPSHOT, NS);
    }

    private static TableDescriptor descriptor(String table, ColumnDescriptor... columns) {
        return new TableDescriptor(NS, table, List.of(columns));
    }

    private static ColumnDescriptor col(String name, ColumnType type) {
        return ColumnDescriptor.builder(name, type).build();
    }

    // ------------------------------------------------------------------
    // onTableCreated
    // ------------------------------------------------------------------

    @Test
    void onTableCreated_registersTableInPexSchema() {
        bridge.onTableCreated(SNAPSHOT, NS, "t",
                descriptor("t", col("id", ColumnType.LONG), col("name", ColumnType.TEXT)));

        assertThat(pexSchema.hasTable("t")).isTrue();
        assertThat(pexSchema.getTable("t")).isInstanceOf(TrackingTable.class);
        assertThat(pexSchema.getTable("t").columns()).extracting(Column::name)
                .containsExactly("id", "name");
    }

    @Test
    void onTableCreated_isIdempotent() {
        TableDescriptor d = descriptor("t", col("id", ColumnType.LONG));
        bridge.onTableCreated(SNAPSHOT, NS, "t", d);
        assertThatCode(() -> bridge.onTableCreated(SNAPSHOT, NS, "t", d))
                .doesNotThrowAnyException();
        assertThat(pexSchema.tables()).hasSize(1);
    }

    @Test
    void onTableCreated_ignoresOtherSnapshotOrNamespace() {
        bridge.onTableCreated("_other", NS, "t1", descriptor("t1", col("id", ColumnType.LONG)));
        bridge.onTableCreated(SNAPSHOT, "other_ns", "t2", descriptor("t2", col("id", ColumnType.LONG)));

        assertThat(pexSchema.hasTable("t1")).isFalse();
        assertThat(pexSchema.hasTable("t2")).isFalse();
    }

    // ------------------------------------------------------------------
    // onTableDropped
    // ------------------------------------------------------------------

    @Test
    void onTableDropped_removesTableFromPexSchema() {
        bridge.onTableCreated(SNAPSHOT, NS, "t", descriptor("t", col("id", ColumnType.LONG)));
        assertThat(pexSchema.hasTable("t")).isTrue();

        bridge.onTableDropped(SNAPSHOT, NS, "t");

        assertThat(pexSchema.hasTable("t")).isFalse();
        // dropping again is a no-op
        assertThatCode(() -> bridge.onTableDropped(SNAPSHOT, NS, "t")).doesNotThrowAnyException();
    }

    @Test
    void onTableDropped_worksWithMdbBackedSchema() throws Exception {
        // Descriptor lives in MDB; the MdbBackedSchema loads it lazily
        schemaEditor.createTable(SNAPSHOT, NS, "t2",
                descriptor("t2", col("id", ColumnType.LONG)));

        MdbBackedSchema mbs = new MdbBackedSchema(NS, rowStore, schemaView, schemaEditor,
                new DefaultSqlTypeRegistry(), SNAPSHOT, NS);
        assertThat(mbs.getTable("t2")).isNotNull(); // lazy load from the descriptor store
        assertThat(mbs.hasTable("t2")).isTrue();

        MdbDdlBridge mdbBridge = new MdbDdlBridge(mbs, rowStore, schemaView, schemaEditor, SNAPSHOT, NS);
        mdbBridge.onTableDropped(SNAPSHOT, NS, "t2");

        assertThat(mbs.hasTable("t2")).isFalse();
    }

    // ------------------------------------------------------------------
    // onColumnAdded / onColumnDropped
    // ------------------------------------------------------------------

    @Test
    void onColumnAdded_addsColumnToExistingTable() {
        bridge.onTableCreated(SNAPSHOT, NS, "t", descriptor("t", col("id", ColumnType.LONG)));

        bridge.onColumnAdded(SNAPSHOT, NS, "t", col("extra", ColumnType.LONG));

        assertThat(pexSchema.getTable("t").columns()).extracting(Column::name)
                .containsExactly("id", "extra");
    }

    @Test
    void onColumnAdded_ignoresUnknownTable() {
        assertThatCode(() -> bridge.onColumnAdded(SNAPSHOT, NS, "nope", col("c", ColumnType.LONG)))
                .doesNotThrowAnyException();
        assertThat(pexSchema.tables()).isEmpty();
    }

    @Test
    void onColumnDropped_removesColumnFromTable() {
        bridge.onTableCreated(SNAPSHOT, NS, "t",
                descriptor("t", col("id", ColumnType.LONG), col("name", ColumnType.TEXT)));

        bridge.onColumnDropped(SNAPSHOT, NS, "t", "name");

        assertThat(pexSchema.getTable("t").columns()).extracting(Column::name)
                .containsExactly("id");
    }

    @Test
    void onColumnDropped_ignoresUnknownTable() {
        assertThatCode(() -> bridge.onColumnDropped(SNAPSHOT, NS, "nope", "c"))
                .doesNotThrowAnyException();
    }

    // ------------------------------------------------------------------
    // interceptDdlResult (after-DDL reconciliation)
    // ------------------------------------------------------------------

    @Test
    void interceptDdlResult_createsMissingMdbDescriptor() throws Exception {
        Table pexTable = new Table("t3", List.of(
                new Column("id", SqlSupport.SqlDataType.BIGINT, false, null, false, 0)),
                List.of());
        pexSchema.addTable(pexTable);
        assertThat(schemaView.descriptor(SNAPSHOT, NS, "t3")).isNull();

        bridge.interceptDdlResult("t3", pexSchema);

        TableDescriptor d = schemaView.descriptor(SNAPSHOT, NS, "t3");
        assertThat(d).isNotNull();
        assertThat(d.columnNames()).containsExactly("id");
    }

    @Test
    void interceptDdlResult_noOpWhenDescriptorExists() throws Exception {
        schemaEditor.createTable(SNAPSHOT, NS, "t4", descriptor("t4", col("id", ColumnType.LONG)));
        Table pexTable = new Table("t4", List.of(
                new Column("id", SqlSupport.SqlDataType.BIGINT, false, null, false, 0)),
                List.of());
        pexSchema.addTable(pexTable);

        assertThatCode(() -> bridge.interceptDdlResult("t4", pexSchema)).doesNotThrowAnyException();
        assertThat(schemaView.descriptor(SNAPSHOT, NS, "t4")).isNotNull();
    }

    @Test
    void interceptDdlResult_ignoresUnknownPexTable() throws Exception {
        assertThatCode(() -> bridge.interceptDdlResult("ghost", pexSchema)).doesNotThrowAnyException();
    }
}
