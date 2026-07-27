package ssg.mdb.sql.bridge;

import ssg.mdb.api.ColumnDescriptor;
import ssg.mdb.api.MdbException;
import ssg.mdb.api.TableDescriptor;
import ssg.mdb.sql.api.RowStore;
import ssg.mdb.sql.api.SchemaEditor;
import ssg.mdb.sql.api.SchemaView;
import ssg.pex.sql.ast.SqlSupport.TableConstraint;
import ssg.pex.sql.dbms.Column;
import ssg.pex.sql.dbms.Row;
import ssg.pex.sql.dbms.Table;

import ssg.mdb.api.PartialFragmentDecider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A PEX-SQL {@link Table} that mirrors every structural mutation (insert, update, delete,
 * add/drop column) into the MDB column-store via a {@link RowStore} and {@link SchemaEditor}.
 *
 * <p>Row identity is tracked via an {@link IdentityHashMap} keyed by the exact {@link Row}
 * object reference so that updates and deletes can locate the corresponding MDB row ID without
 * embedding hidden columns in the row data.</p>
 */
public class TrackingTable extends Table {

    private static final Logger log = LoggerFactory.getLogger(TrackingTable.class);

    /**
     * Row bits used by {@link ssg.mdb.sql.core.ColumnStoreRowStore} when encoding row IDs.
     * Matches {@code ColumnStoreRowStore.DEFAULT_ROW_BITS} (32).
     */
    private static final int DEFAULT_ROW_BITS = 32;

    /**
     * Rows per fragment — matches {@code ColumnStoreRowStore.ROWS_PER_FRAGMENT} (65535).
     * Used to map a row ID to its fragment bucket.
     */
    static final int ROWS_PER_FRAGMENT = 65535;

    private final RowStore rowStore;
    private final SchemaView schemaView;
    private final SchemaEditor schemaEditor;
    private final String snapshot;
    private final String namespace;
    /** Maps each live Row object to its MDB row ID. */
    private final IdentityHashMap<Row, Long> rowIdMap = new IdentityHashMap<>();

    /**
     * Tracks MDB row IDs that were modified (updated or deleted) within the current
     * logical transaction / flush window. Populated by {@link #updateRow} and
     * {@link #removeRow}; cleared by {@link #clearModifiedTracking()}.
     *
     * <p>This set is used by {@link #analysePartialFragments()} to determine, per
     * fragment, whether fewer than 25% of rows were modified — in which case the
     * underlying store should write a partial fragment instead of a full one.</p>
     */
    private final Set<Long> modifiedRowIds = new HashSet<>();

    /**
     * Hash indexes for fast equi-predicate lookups.
     * Outer key: column name (lower-cased). Inner key: column value. Value: list of MDB row IDs.
     * Indexes are built lazily on first access for NOT NULL columns only.
     */
    private final Map<String, Map<Object, List<Long>>> columnIndexes = new ConcurrentHashMap<>();
    /** Set of column names for which an index has already been built (lower-cased). */
    private final Map<String, Boolean> indexBuilt = new ConcurrentHashMap<>();

    public TrackingTable(String name, List<Column> columns, List<TableConstraint> constraints,
                         RowStore rowStore, SchemaView schemaView, SchemaEditor schemaEditor,
                         String snapshot, String namespace) {
        super(name, columns, constraints);
        this.rowStore = rowStore;
        this.schemaView = schemaView;
        this.schemaEditor = schemaEditor;
        this.snapshot = snapshot;
        this.namespace = namespace;
    }

    /**
     * Pre-populate this table with a row that already exists in MDB.
     * Used during lazy loading from {@link MdbBackedSchema}.
     */
    void loadRow(Row row, long rowId) {
        super.addRow(row);
        rowIdMap.put(row, rowId);
    }

    // ---- DML mirrors -------------------------------------------------------

    @Override
    public void addRow(Row row) {
        super.addRow(row);
        try {
            Object[] mdbValues = toMdbValues(row);
            long rowId = rowStore.insertRow(snapshot, namespace, name(), mdbValues);
            rowIdMap.put(row, rowId);
            indexAddRow(row, rowId);
        } catch (MdbException e) {
            throw new RuntimeException("MDB insertRow failed for table " + name(), e);
        }
    }

    @Override
    public void removeRow(int index) {
        // Read row BEFORE super.removeRow removes it
        Row row = rows().get(index);
        Long rowId = rowIdMap.remove(row);
        super.removeRow(index);
        if (rowId != null) {
            modifiedRowIds.add(rowId);
            indexRemoveRow(row, rowId);
            try {
                rowStore.deleteRow(snapshot, namespace, name(), rowId);
            } catch (MdbException e) {
                throw new RuntimeException("MDB deleteRow failed for table " + name(), e);
            }
        }
    }

    @Override
    public void updateRow(int index, Row newRow) {
        Row oldRow = rows().get(index);
        Long rowId = rowIdMap.remove(oldRow);
        super.updateRow(index, newRow);
        if (rowId != null) {
            modifiedRowIds.add(rowId);
            indexRemoveRow(oldRow, rowId);
            rowIdMap.put(newRow, rowId);
            indexAddRow(newRow, rowId);
            try {
                Object[] mdbValues = toMdbValues(newRow);
                rowStore.updateRow(snapshot, namespace, name(), rowId, mdbValues);
            } catch (MdbException e) {
                throw new RuntimeException("MDB updateRow failed for table " + name(), e);
            }
        }
    }

    // ---- DDL mirrors -------------------------------------------------------

    @Override
    public void addColumn(Column col) {
        super.addColumn(col);
        if (schemaEditor != null) {
            try {
                TableDescriptor descriptor = schemaView.descriptor(snapshot, namespace, name());
                if (descriptor != null) {
                    MdbSchemaAdapter adapter = new MdbSchemaAdapter();
                    ColumnDescriptor mdbCol = adapter.toColumnDescriptor(col,
                            new ssg.mdb.sql.core.DefaultSqlTypeRegistry());
                    schemaEditor.addColumn(snapshot, namespace, name(), mdbCol);
                }
            } catch (MdbException e) {
                throw new RuntimeException("MDB addColumn failed for table " + name(), e);
            }
        }
    }

    @Override
    public void dropColumn(String columnName) {
        super.dropColumn(columnName);
        if (schemaEditor != null) {
            try {
                schemaEditor.dropColumn(snapshot, namespace, name(), columnName);
            } catch (MdbException e) {
                throw new RuntimeException("MDB dropColumn failed for table " + name(), e);
            }
        }
    }

    // ---- Helpers -----------------------------------------------------------

    private Object[] toMdbValues(Row row) {
        List<Column> cols = columns();
        TableDescriptor descriptor;
        try {
            descriptor = schemaView != null
                    ? schemaView.descriptor(snapshot, namespace, name())
                    : null;
        } catch (MdbException e) {
            descriptor = null;
        }
        Object[] result = new Object[cols.size()];
        for (int i = 0; i < cols.size(); i++) {
            Object pexVal = row.getValue(i);
            if (descriptor != null) {
                ColumnDescriptor cd = descriptor.column(cols.get(i).name());
                result[i] = cd != null ? SqlTypeConversions.toMdbValue(pexVal, cd) : pexVal;
            } else {
                result[i] = pexVal;
            }
        }
        return result;
    }

    // ---- Hash index helpers ------------------------------------------------

    /**
     * Returns true if the column at position {@code colIdx} is NOT NULL (i.e., eligible
     * for hash-indexing).
     */
    private boolean isNotNullColumn(int colIdx) {
        Column col = columns().get(colIdx);
        return !col.nullable();
    }

    /**
     * Lazily builds (or retrieves) the hash index for {@code columnName}.
     * Returns {@code null} if the column does not exist.
     * Nullable columns are indexed too — NULL values are simply excluded from the
     * index since NULL cannot participate in a conflict check.
     */
    private Map<Object, List<Long>> getOrBuildIndex(String columnName) {
        String key = columnName.toLowerCase();
        Boolean built = indexBuilt.get(key);
        if (Boolean.TRUE.equals(built)) {
            return columnIndexes.get(key);
        }
        // First access — build the index for any existing column
        List<Column> cols = columns();
        int colIdx = -1;
        for (int i = 0; i < cols.size(); i++) {
            if (cols.get(i).name().equalsIgnoreCase(columnName)) {
                colIdx = i;
                break;
            }
        }
        if (colIdx < 0) {
            indexBuilt.put(key, Boolean.FALSE);
            return null;
        }
        Map<Object, List<Long>> idx = new HashMap<>();
        List<Row> allRows = rows();
        for (Row r : allRows) {
            Long rowId = rowIdMap.get(r);
            if (rowId == null) continue;
            Object val = r.getValue(colIdx);
            if (val != null) {
                idx.computeIfAbsent(val, v -> new ArrayList<>()).add(rowId);
            }
        }
        columnIndexes.put(key, idx);
        indexBuilt.put(key, Boolean.TRUE);
        return idx;
    }

    /** Adds a row's column values to all already-built indexes. */
    private void indexAddRow(Row row, long rowId) {
        List<Column> cols = columns();
        for (int i = 0; i < cols.size(); i++) {
            String key = cols.get(i).name().toLowerCase();
            if (!Boolean.TRUE.equals(indexBuilt.get(key))) continue;
            Object val = row.getValue(i);
            if (val == null) continue;
            columnIndexes.get(key).computeIfAbsent(val, v -> new ArrayList<>()).add(rowId);
        }
    }

    /** Removes a row's column values from all already-built indexes. */
    private void indexRemoveRow(Row row, long rowId) {
        List<Column> cols = columns();
        for (int i = 0; i < cols.size(); i++) {
            String key = cols.get(i).name().toLowerCase();
            if (!Boolean.TRUE.equals(indexBuilt.get(key))) continue;
            Object val = row.getValue(i);
            if (val == null) continue;
            Map<Object, List<Long>> idx = columnIndexes.get(key);
            if (idx == null) continue;
            List<Long> ids = idx.get(val);
            if (ids != null) {
                ids.remove(rowId);
                if (ids.isEmpty()) idx.remove(val);
            }
        }
    }

    /**
     * Looks up row IDs matching {@code value} in the hash index for {@code columnName}.
     * Builds the index lazily on first call.  Returns an empty list (not null) when
     * no rows match.  Returns {@code null} when the column does not exist;
     * callers must fall back to a full scan in that case.
     *
     * @param columnName column to look up
     * @param value      the value to search for
     * @return unmodifiable list of matching MDB row IDs, or {@code null} if no index exists
     */
    public List<Long> lookupByIndex(String columnName, Object value) {
        Map<Object, List<Long>> idx = getOrBuildIndex(columnName);
        if (idx == null) return null;
        List<Long> ids = idx.get(value);
        return ids == null ? Collections.emptyList() : Collections.unmodifiableList(ids);
    }

    // ---- Partial fragment support ------------------------------------------

    /**
     * Analyses the set of modified row IDs and, for each fragment that was touched,
     * determines whether fewer than 25% of its rows were modified (using
     * {@link PartialFragmentDecider#preferPartial}).
     *
     * <p>The method logs a debug message per fragment summarising the decision.
     * Callers (e.g. the commit/flush path in {@link MdbSqlDatabase}) can use the
     * returned map to decide which fragments should be written as partial fragments.
     *
     * <p><b>Injection point note:</b> Actually writing the partial {@code .pfrag}
     * bytes requires access to per-column data and the {@link ssg.mdb.api.FragmentStore}
     * directly. The recommended approach is to call
     * {@code PartialFragmentComposer.compose()} (from {@code mdb-tx}) with the set
     * of modified row indices returned by this map.
     *
     * <pre>
     * // TODO: wire partial write when RowStore exposes writePartialFragment(...)
     * //   Suggested API:
     * //   rowStore.writePartialFragment(FragmentId, int[] rowIndices, Object[] values, ColumnDescriptor)
     * //   Until then, RowStore continues to write full fragments.
     * </pre>
     *
     * @return map of fragmentId → {@code true} if partial is preferred,
     *         {@code false} if full fragment should be written
     */
    public Map<Long, Boolean> analysePartialFragments() {
        if (modifiedRowIds.isEmpty()) return Collections.emptyMap();

        // Group modified row IDs by fragment.
        // fragmentId for a rowId = rowId / ROWS_PER_FRAGMENT  (slot-based decomposition
        // matching ColumnStoreRowStore which uses rowSlot = fragId * ROWS_PER_FRAGMENT + rowIndex).
        Map<Long, Integer> modifiedPerFragment = new HashMap<>();
        for (long rowId : modifiedRowIds) {
            // Use the DEFAULT_ROW_BITS shift to recover fragId (matches ColumnStoreRowStore).
            // ColumnStoreRowStore.encodeRowId = (fragId << 32) | rowIndex when rowBits=32.
            long fragId = rowId >>> DEFAULT_ROW_BITS;
            modifiedPerFragment.merge(fragId, 1, Integer::sum);
        }

        // Count total live rows per fragment.
        Map<Long, Integer> totalPerFragment = new HashMap<>();
        for (Long rowId : rowIdMap.values()) {
            long fragId = rowId >>> DEFAULT_ROW_BITS;
            totalPerFragment.merge(fragId, 1, Integer::sum);
        }

        Map<Long, Boolean> result = new HashMap<>();
        for (Map.Entry<Long, Integer> e : modifiedPerFragment.entrySet()) {
            long fragId = e.getKey();
            int modified = e.getValue();
            int total = totalPerFragment.getOrDefault(fragId, modified);
            boolean usePartial = PartialFragmentDecider.preferPartial(modified, total);
            result.put(fragId, usePartial);
            log.debug("table={} fragId={} modified={}/{} preferPartial={}",
                    name(), fragId, modified, total, usePartial);
        }
        return Collections.unmodifiableMap(result);
    }

    /**
     * Clears the set of modified row IDs accumulated since the last call.
     * Should be called after a transaction commits or after
     * {@link #analysePartialFragments()} has been acted upon.
     */
    public void clearModifiedTracking() {
        modifiedRowIds.clear();
    }

    /**
     * Returns an unmodifiable view of the modified row IDs accumulated in this
     * tracking window. Useful for callers that need the raw set (e.g. tests).
     */
    public Set<Long> modifiedRowIds() {
        return Collections.unmodifiableSet(modifiedRowIds);
    }

    // ---- Accessors for bridge internals -----------------------------------

    public RowStore rowStore() { return rowStore; }
    public SchemaView schemaView() { return schemaView; }
    public SchemaEditor schemaEditor() { return schemaEditor; }
    public String snapshot() { return snapshot; }
    public String namespace() { return namespace; }
    public IdentityHashMap<Row, Long> rowIdMap() { return rowIdMap; }
}
