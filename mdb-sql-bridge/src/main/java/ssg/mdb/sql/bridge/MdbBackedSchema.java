package ssg.mdb.sql.bridge;

import ssg.mdb.api.MdbException;
import ssg.mdb.api.TableDescriptor;
import ssg.mdb.sql.api.RowScanResult;
import ssg.mdb.sql.api.RowStore;
import ssg.mdb.sql.api.SchemaEditor;
import ssg.mdb.sql.api.SchemaView;
import ssg.mdb.sql.api.SqlTypeRegistry;
import ssg.pex.sql.ast.SqlSupport.SqlDataType;
import ssg.pex.sql.dbms.Column;
import ssg.pex.sql.dbms.Row;
import ssg.pex.sql.dbms.Schema;
import ssg.pex.sql.dbms.Table;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A PEX-SQL {@link Schema} backed by an MDB namespace.
 *
 * <p>Tables are loaded lazily on first access: if the table exists in MDB but has not
 * yet been loaded, {@link #getTable(String)} fetches its descriptor and all existing rows
 * from MDB and constructs a {@link TrackingTable} that will mirror future mutations.</p>
 *
 * <p>DDL operations (CREATE TABLE / DROP TABLE) that go through the PEX DDL executor will
 * call {@link #addTable(Table)} / {@link #removeTable(String)}, which this class intercepts
 * to keep MDB in sync.</p>
 */
public class MdbBackedSchema extends Schema {

    private final RowStore rowStore;
    private final SchemaView schemaView;
    private final SchemaEditor schemaEditor;
    private final SqlTypeRegistry typeRegistry;
    private final String snapshot;
    private final String namespace;
    private final MdbSchemaAdapter adapter;

    /** Cache of already-loaded TrackingTable instances keyed by lowercase table name. */
    private final Map<String, TrackingTable> tableCache = new ConcurrentHashMap<>();

    public MdbBackedSchema(String schemaName, RowStore rowStore, SchemaView schemaView,
                           SchemaEditor schemaEditor, SqlTypeRegistry typeRegistry,
                           String snapshot, String namespace) {
        super(schemaName);
        this.rowStore = rowStore;
        this.schemaView = schemaView;
        this.schemaEditor = schemaEditor;
        this.typeRegistry = typeRegistry;
        this.snapshot = snapshot;
        this.namespace = namespace;
        this.adapter = new MdbSchemaAdapter();
    }

    // ---- Schema overrides --------------------------------------------------

    @Override
    public Table getTable(String name) {
        String key = name.toLowerCase();
        // Check in-memory cache / super first
        Table cached = super.getTable(name);
        if (cached != null) {
            return cached;
        }
        // Attempt to load from MDB
        TrackingTable loaded = loadFromMdb(key);
        if (loaded != null) {
            tableCache.put(key, loaded);
            super.addTable(loaded);
            return loaded;
        }
        return null;
    }

    @Override
    public boolean hasTable(String name) {
        // Delegate only to the in-memory parent: MDB descriptor files are not
        // deleted on dropTable (no delete API), so checking the store here would
        // incorrectly report "exists" after a DROP TABLE.
        return super.hasTable(name);
    }

    @Override
    public void addTable(Table table) {
        super.addTable(table);
        if (table instanceof TrackingTable tt) {
            tableCache.put(table.name().toLowerCase(), tt);
        } else {
            // A plain Table is being added (e.g. by DDL executor after CREATE TABLE).
            // Create the corresponding MDB descriptor.
            try {
                TableDescriptor descriptor = adapter.toTableDescriptor(
                        namespace, table.name(), table.columns(), typeRegistry);
                schemaEditor.createTable(snapshot, namespace, table.name(), descriptor);
                // Replace with a TrackingTable
                TrackingTable tt = new TrackingTable(table.name(), table.columns(), table.constraints(),
                        rowStore, schemaView, schemaEditor, snapshot, namespace);
                // Re-register as tracking table (super already has the plain one; replace it)
                super.addTable(tt);
                tableCache.put(table.name().toLowerCase(), tt);
                // Transfer any rows the plain Table already holds (e.g. CTE temp tables)
                for (ssg.pex.sql.dbms.Row row : table.rows()) {
                    tt.addRow(row);
                }
            } catch (MdbException e) {
                throw new RuntimeException("MDB createTable failed for " + table.name(), e);
            }
        }
    }

    @Override
    public void removeTable(String name) {
        tableCache.remove(name.toLowerCase());
        super.removeTable(name);
        try {
            schemaEditor.dropTable(snapshot, namespace, name);
        } catch (MdbException e) {
            throw new RuntimeException("MDB dropTable failed for " + name, e);
        }
    }

    // ---- Lazy loading from MDB ---------------------------------------------

    private TrackingTable loadFromMdb(String tableName) {
        try {
            TableDescriptor descriptor = schemaView.descriptor(snapshot, namespace, tableName);
            if (descriptor == null) {
                return null;
            }
            List<Column> columns = adapter.toColumns(descriptor);
            TrackingTable table = new TrackingTable(tableName, columns, List.of(),
                    rowStore, schemaView, schemaEditor, snapshot, namespace);

            // Pre-populate with existing rows
            RowScanResult scan = rowStore.scanRows(snapshot, namespace, tableName);
            long[] rowIds = scan.rowIds();
            List<Object[]> mdbRows = scan.rows();
            for (int i = 0; i < rowIds.length; i++) {
                Object[] mdbValues = mdbRows.get(i);
                Object[] pexValues = new Object[columns.size()];
                for (int j = 0; j < columns.size() && j < mdbValues.length; j++) {
                    SqlDataType sqlType = columns.get(j).dataType();
                    pexValues[j] = SqlTypeConversions.toPexValue(mdbValues[j], sqlType);
                }
                Row row = new Row(pexValues);
                table.loadRow(row, rowIds[i]);
            }
            return table;
        } catch (MdbException e) {
            // Table does not exist in MDB; return null so DDL executor can create it
            return null;
        }
    }

    // ---- Accessors ---------------------------------------------------------

    public String snapshot() { return snapshot; }
    public String namespace() { return namespace; }
    public RowStore rowStore() { return rowStore; }
    public SchemaView schemaView() { return schemaView; }
    public SchemaEditor schemaEditor() { return schemaEditor; }

    /**
     * Removes a table from the in-memory PEX schema and the local tableCache
     * WITHOUT issuing a {@code schemaEditor.dropTable()} call to MDB.
     *
     * <p>Used during temp-table cleanup: the temp table lives in the {@code _temp}
     * namespace (handled by the temp-schema instance); the public-schema instance
     * only holds a reference to the same {@link TrackingTable} and must not attempt
     * to drop a table that does not exist in its namespace.</p>
     */
    public void removeFromMemoryOnly(String name) {
        tableCache.remove(name.toLowerCase());
        super.removeTable(name);
    }
}
