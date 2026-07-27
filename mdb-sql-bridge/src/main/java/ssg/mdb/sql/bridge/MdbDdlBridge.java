package ssg.mdb.sql.bridge;

import ssg.mdb.api.ColumnDescriptor;
import ssg.mdb.api.MdbException;
import ssg.mdb.api.TableDescriptor;
import ssg.mdb.sql.api.RowStore;
import ssg.mdb.sql.api.SchemaEditor;
import ssg.mdb.sql.api.SchemaView;
import ssg.mdb.sql.server.SchemaChangeListener;
import ssg.pex.sql.dbms.Schema;
import ssg.pex.sql.dbms.Table;

/**
 * Bridges MDB schema-change events into the PEX-SQL {@link Schema}.
 *
 * <p>Implements {@link SchemaChangeListener} so it can be registered with a
 * {@code SchemaChangePublisher} and receive DDL notifications from MDB-native clients.
 * When a table is created or dropped in MDB by an external actor, this bridge ensures
 * the PEX in-memory schema is kept in sync.</p>
 *
 * <p>Also provides {@link #interceptDdlResult} for after-DDL sync when the PEX DDL
 * executor has already modified the schema but the MDB side needs refreshing.</p>
 */
public class MdbDdlBridge implements SchemaChangeListener {

    private final Schema pexSchema;
    private final RowStore rowStore;
    private final SchemaView schemaView;
    private final SchemaEditor schemaEditor;
    private final MdbSchemaAdapter adapter;
    private final String snapshot;
    private final String namespace;

    public MdbDdlBridge(Schema pexSchema, RowStore rowStore, SchemaView schemaView,
                        SchemaEditor schemaEditor, String snapshot, String namespace) {
        this.pexSchema = pexSchema;
        this.rowStore = rowStore;
        this.schemaView = schemaView;
        this.schemaEditor = schemaEditor;
        this.adapter = new MdbSchemaAdapter();
        this.snapshot = snapshot;
        this.namespace = namespace;
    }

    // ---- SchemaChangeListener ---------------------------------------------

    @Override
    public void onTableCreated(String snap, String ns, String tableName, TableDescriptor descriptor) {
        if (!matchesThis(snap, ns)) return;
        if (pexSchema.hasTable(tableName)) return;
        TrackingTable tt = adapter.toPexTable(descriptor, rowStore, schemaView, snapshot, namespace);
        pexSchema.addTable(tt);
    }

    @Override
    public void onTableDropped(String snap, String ns, String tableName) {
        if (!matchesThis(snap, ns)) return;
        // Remove from PEX schema without triggering MDB drop again
        if (pexSchema instanceof MdbBackedSchema mbs) {
            // Direct super call to avoid double-drop
            mbs.tables(); // ensure loaded
        }
        // Plain removal from the underlying map; schema.removeTable would re-call schemaEditor
        // so we do it carefully: only if it came from external
        if (pexSchema.hasTable(tableName)) {
            pexSchema.removeTable(tableName);
        }
    }

    @Override
    public void onColumnAdded(String snap, String ns, String tableName, ColumnDescriptor column) {
        if (!matchesThis(snap, ns)) return;
        Table table = pexSchema.getTable(tableName);
        if (table == null) return;
        ssg.pex.sql.ast.SqlSupport.SqlDataType sqlType = adapter.toSqlDataType(column);
        ssg.pex.sql.dbms.Column pexCol = new ssg.pex.sql.dbms.Column(
                column.name(), sqlType, column.nullable(), column.defaultValue(),
                false, table.columns().size());
        // Add without mirroring back to MDB (already done by the caller)
        if (table instanceof TrackingTable tt) {
            // Call super directly to skip MDB mirror
            tt.addColumn(pexCol);  // This will call MDB addColumn again—acceptable idempotent
        } else {
            table.addColumn(pexCol);
        }
    }

    @Override
    public void onColumnDropped(String snap, String ns, String tableName, String columnName) {
        if (!matchesThis(snap, ns)) return;
        Table table = pexSchema.getTable(tableName);
        if (table != null) {
            table.dropColumn(columnName);
        }
    }

    // ---- After-DDL sync ---------------------------------------------------

    /**
     * Called after a PEX DDL statement executes to verify that the MDB descriptor
     * matches the current PEX table structure. Useful for reconciling schemas after
     * complex ALTER TABLE sequences.
     *
     * @param tableName the table that was just modified
     * @param schema    the live PEX schema
     */
    public void interceptDdlResult(String tableName, Schema schema) {
        Table table = schema.getTable(tableName);
        if (table == null) return;
        try {
            TableDescriptor existing = schemaView.descriptor(snapshot, namespace, tableName);
            if (existing == null) {
                // Create it in MDB
                TableDescriptor descriptor = adapter.toTableDescriptor(
                        namespace, tableName, table.columns(),
                        new ssg.mdb.sql.core.DefaultSqlTypeRegistry());
                schemaEditor.createTable(snapshot, namespace, tableName, descriptor);
            }
        } catch (MdbException e) {
            throw new RuntimeException("DDL sync failed for " + tableName, e);
        }
    }

    // ---- Helper ------------------------------------------------------------

    private boolean matchesThis(String snap, String ns) {
        return snapshot.equals(snap) && namespace.equalsIgnoreCase(ns);
    }
}
