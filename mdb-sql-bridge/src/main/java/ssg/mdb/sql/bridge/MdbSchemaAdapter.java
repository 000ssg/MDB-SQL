package ssg.mdb.sql.bridge;

import ssg.mdb.api.ColumnDescriptor;
import ssg.mdb.api.ColumnType;
import ssg.mdb.api.TableDescriptor;
import ssg.mdb.sql.api.RowStore;
import ssg.mdb.sql.api.SchemaView;
import ssg.mdb.sql.api.SqlTypeRegistry;
import ssg.pex.sql.ast.SqlSupport.SqlDataType;
import ssg.pex.sql.ast.SqlSupport.TableConstraint;
import ssg.pex.sql.dbms.Column;

import java.util.ArrayList;
import java.util.List;

/**
 * Adapts MDB schema descriptors to PEX-SQL schema objects and vice versa.
 */
public final class MdbSchemaAdapter {

    public MdbSchemaAdapter() {}

    /**
     * Convert an MDB {@link TableDescriptor} column list to PEX-SQL {@link Column} list.
     * Ordinals are assigned sequentially starting from 0.
     */
    public List<Column> toColumns(TableDescriptor descriptor) {
        List<ColumnDescriptor> mdbCols = descriptor.columns();
        List<Column> result = new ArrayList<>(mdbCols.size());
        for (int i = 0; i < mdbCols.size(); i++) {
            ColumnDescriptor cd = mdbCols.get(i);
            SqlDataType sqlType = toSqlDataType(cd);
            boolean autoIncrement = false; // MDB does not have native auto-increment
            result.add(new Column(cd.name(), sqlType, cd.nullable(), cd.defaultValue(), autoIncrement, i));
        }
        return result;
    }

    /**
     * Build a {@link TrackingTable} from an MDB {@link TableDescriptor}.
     * The table will mirror all mutations back to MDB via the given {@link RowStore}.
     */
    public TrackingTable toPexTable(TableDescriptor descriptor, RowStore rowStore,
                                    SchemaView schemaView, String snapshot, String namespace) {
        List<Column> columns = toColumns(descriptor);
        return new TrackingTable(descriptor.table(), columns, List.of(),
                rowStore, schemaView, null, snapshot, namespace);
    }

    /**
     * Build an MDB {@link TableDescriptor} from a PEX-SQL table name and column list.
     */
    public TableDescriptor toTableDescriptor(String ns, String tableName, List<Column> columns,
                                              SqlTypeRegistry registry) {
        List<ColumnDescriptor> mdbCols = new ArrayList<>(columns.size());
        for (Column col : columns) {
            mdbCols.add(toColumnDescriptor(col, registry));
        }
        return new TableDescriptor(ns, tableName, mdbCols);
    }

    /**
     * Convert a single PEX-SQL {@link Column} to an MDB {@link ColumnDescriptor}.
     */
    public ColumnDescriptor toColumnDescriptor(Column col, SqlTypeRegistry registry) {
        String sqlTypeName = col.dataType().name();
        ColumnDescriptor.Builder builder = registry.fromSqlType(sqlTypeName, null, null);
        if (builder == null) {
            // Fallback: map by SqlDataType
            builder = fallbackBuilder(col.name(), col.dataType());
        } else {
            builder = ColumnDescriptor.builder(col.name(), builder.build().type());
        }
        return builder
                .nullable(col.nullable())
                .defaultValue(col.defaultValue())
                .build();
    }

    private ColumnDescriptor.Builder fallbackBuilder(String name, SqlDataType sqlType) {
        ColumnType ct = switch (sqlType) {
            case INTEGER -> ColumnType.INT;
            case BIGINT -> ColumnType.LONG;
            case FLOAT, DOUBLE -> ColumnType.DOUBLE;
            case DECIMAL -> ColumnType.DECIMAL;
            case VARCHAR, TEXT -> ColumnType.TEXT;
            case BOOLEAN -> ColumnType.BOOLEAN;
            case DATE, TIMESTAMP -> ColumnType.LONG;
            case BLOB -> ColumnType.BYTE_ARRAY;
        };
        return ColumnDescriptor.builder(name, ct);
    }

    /**
     * Map an MDB {@link ColumnDescriptor} to the closest PEX-SQL {@link SqlDataType}.
     */
    public SqlDataType toSqlDataType(ColumnDescriptor col) {
        if (col.sqlTypeName() != null && !col.sqlTypeName().isBlank()) {
            try {
                return SqlDataType.valueOf(col.sqlTypeName().toUpperCase());
            } catch (IllegalArgumentException ignored) {
                // fall through to type-based mapping
            }
        }
        return switch (col.type()) {
            case INT -> SqlDataType.INTEGER;
            case LONG -> SqlDataType.BIGINT;
            case DOUBLE -> SqlDataType.DOUBLE;
            case DECIMAL -> SqlDataType.DECIMAL;
            case TEXT -> SqlDataType.TEXT;
            case CHAR -> SqlDataType.VARCHAR;
            case BYTE -> SqlDataType.INTEGER;
            case BOOLEAN -> SqlDataType.BOOLEAN;
            case REFERENCE -> SqlDataType.BIGINT;
            case BYTE_ARRAY -> SqlDataType.BLOB;
        };
    }
}
