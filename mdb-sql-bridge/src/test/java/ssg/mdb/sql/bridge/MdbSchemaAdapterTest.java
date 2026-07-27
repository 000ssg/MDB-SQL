package ssg.mdb.sql.bridge;

import org.junit.jupiter.api.Test;
import ssg.mdb.api.ColumnDescriptor;
import ssg.mdb.api.ColumnType;
import ssg.mdb.api.TableDescriptor;
import ssg.mdb.sql.core.DefaultSqlTypeRegistry;
import ssg.pex.sql.ast.SqlSupport.SqlDataType;
import ssg.pex.sql.dbms.Column;

import java.util.List;

import static org.assertj.core.api.Assertions.*;

/**
 * Unit tests for {@link MdbSchemaAdapter} — bidirectional conversion between
 * MDB column/table descriptors and PEX-SQL column/table definitions.
 */
class MdbSchemaAdapterTest {

    private final MdbSchemaAdapter adapter = new MdbSchemaAdapter();
    private final DefaultSqlTypeRegistry registry = new DefaultSqlTypeRegistry();

    // -------------------------------------------------------------------------
    // toSqlDataType — MDB ColumnType → PEX SqlDataType
    // -------------------------------------------------------------------------

    @Test
    void toSqlDataType_int_mapsToInteger() {
        ColumnDescriptor cd = ColumnDescriptor.builder("n", ColumnType.INT).build();
        assertThat(adapter.toSqlDataType(cd)).isEqualTo(SqlDataType.INTEGER);
    }

    @Test
    void toSqlDataType_long_mapsToBigint() {
        ColumnDescriptor cd = ColumnDescriptor.builder("n", ColumnType.LONG).build();
        assertThat(adapter.toSqlDataType(cd)).isEqualTo(SqlDataType.BIGINT);
    }

    @Test
    void toSqlDataType_double_mapsToDouble() {
        ColumnDescriptor cd = ColumnDescriptor.builder("n", ColumnType.DOUBLE).build();
        assertThat(adapter.toSqlDataType(cd)).isEqualTo(SqlDataType.DOUBLE);
    }

    @Test
    void toSqlDataType_text_mapsToText() {
        ColumnDescriptor cd = ColumnDescriptor.builder("s", ColumnType.TEXT).build();
        assertThat(adapter.toSqlDataType(cd)).isEqualTo(SqlDataType.TEXT);
    }

    @Test
    void toSqlDataType_char_mapsToVarchar() {
        ColumnDescriptor cd = ColumnDescriptor.builder("c", ColumnType.CHAR).build();
        assertThat(adapter.toSqlDataType(cd)).isEqualTo(SqlDataType.VARCHAR);
    }

    @Test
    void toSqlDataType_boolean_mapsToBoolean() {
        ColumnDescriptor cd = ColumnDescriptor.builder("flag", ColumnType.BOOLEAN).build();
        assertThat(adapter.toSqlDataType(cd)).isEqualTo(SqlDataType.BOOLEAN);
    }

    @Test
    void toSqlDataType_byteArray_mapsToBlob() {
        ColumnDescriptor cd = ColumnDescriptor.builder("data", ColumnType.BYTE_ARRAY).build();
        assertThat(adapter.toSqlDataType(cd)).isEqualTo(SqlDataType.BLOB);
    }

    @Test
    void toSqlDataType_reference_mapsToBigint() {
        ColumnDescriptor cd = ColumnDescriptor.builder("ref", ColumnType.REFERENCE).build();
        assertThat(adapter.toSqlDataType(cd)).isEqualTo(SqlDataType.BIGINT);
    }

    @Test
    void toSqlDataType_byte_mapsToInteger() {
        ColumnDescriptor cd = ColumnDescriptor.builder("b", ColumnType.BYTE).build();
        assertThat(adapter.toSqlDataType(cd)).isEqualTo(SqlDataType.INTEGER);
    }

    @Test
    void toSqlDataType_usesSqlTypeNameWhenAvailable() {
        // If sqlTypeName is set on the descriptor, it should take precedence
        ColumnDescriptor cd = ColumnDescriptor.builder("d", ColumnType.LONG)
                .sqlTypeName("TIMESTAMP")
                .build();
        assertThat(adapter.toSqlDataType(cd)).isEqualTo(SqlDataType.TIMESTAMP);
    }

    @Test
    void toSqlDataType_unknownSqlTypeName_fallsBackToType() {
        // An unrecognised sqlTypeName should fall through to type-based mapping
        ColumnDescriptor cd = ColumnDescriptor.builder("x", ColumnType.INT)
                .sqlTypeName("UNKNOWN_TYPE_XYZ")
                .build();
        assertThat(adapter.toSqlDataType(cd)).isEqualTo(SqlDataType.INTEGER);
    }

    // -------------------------------------------------------------------------
    // toColumns — TableDescriptor → List<Column>
    // -------------------------------------------------------------------------

    @Test
    void toColumns_mapsOrdinals() {
        TableDescriptor desc = new TableDescriptor("ns", "t", List.of(
                ColumnDescriptor.builder("id", ColumnType.INT).nullable(false).build(),
                ColumnDescriptor.builder("name", ColumnType.TEXT).nullable(true).build()
        ));

        List<Column> cols = adapter.toColumns(desc);

        assertThat(cols).hasSize(2);
        assertThat(cols.get(0).name()).isEqualTo("id");
        assertThat(cols.get(0).ordinal()).isEqualTo(0);
        assertThat(cols.get(0).nullable()).isFalse();
        assertThat(cols.get(1).name()).isEqualTo("name");
        assertThat(cols.get(1).ordinal()).isEqualTo(1);
        assertThat(cols.get(1).nullable()).isTrue();
    }

    @Test
    void toColumns_preservesDefaultValue() {
        TableDescriptor desc = new TableDescriptor("ns", "t", List.of(
                ColumnDescriptor.builder("score", ColumnType.INT)
                        .defaultValue(42)
                        .nullable(true)
                        .build()
        ));

        List<Column> cols = adapter.toColumns(desc);
        assertThat(cols.get(0).defaultValue()).isEqualTo(42);
    }

    @Test
    void toColumns_emptyTable() {
        TableDescriptor desc = new TableDescriptor("ns", "t", List.of());
        assertThat(adapter.toColumns(desc)).isEmpty();
    }

    // -------------------------------------------------------------------------
    // toColumnDescriptor — PEX Column → MDB ColumnDescriptor
    // -------------------------------------------------------------------------

    @Test
    void toColumnDescriptor_preservesNullable() {
        Column col = new Column("id", SqlDataType.INTEGER, false, null, false, 0);
        ColumnDescriptor cd = adapter.toColumnDescriptor(col, registry);
        assertThat(cd.nullable()).isFalse();
    }

    @Test
    void toColumnDescriptor_preservesDefaultValue() {
        Column col = new Column("score", SqlDataType.INTEGER, true, 99, false, 0);
        ColumnDescriptor cd = adapter.toColumnDescriptor(col, registry);
        assertThat(cd.defaultValue()).isEqualTo(99);
    }

    @Test
    void toColumnDescriptor_varchar_mapsToText() {
        Column col = new Column("label", SqlDataType.VARCHAR, true, null, false, 0);
        ColumnDescriptor cd = adapter.toColumnDescriptor(col, registry);
        assertThat(cd.type()).isIn(ColumnType.TEXT, ColumnType.CHAR); // acceptable mappings
    }

    @Test
    void toColumnDescriptor_bigint_mapsToLong() {
        Column col = new Column("ts", SqlDataType.BIGINT, true, null, false, 0);
        ColumnDescriptor cd = adapter.toColumnDescriptor(col, registry);
        assertThat(cd.type()).isEqualTo(ColumnType.LONG);
    }

    @Test
    void toColumnDescriptor_blob_mapsToByteArray() {
        Column col = new Column("data", SqlDataType.BLOB, true, null, false, 0);
        ColumnDescriptor cd = adapter.toColumnDescriptor(col, registry);
        assertThat(cd.type()).isEqualTo(ColumnType.BYTE_ARRAY);
    }

    // -------------------------------------------------------------------------
    // toTableDescriptor — roundtrip
    // -------------------------------------------------------------------------

    @Test
    void toTableDescriptor_roundtrip_columnCount() {
        List<Column> cols = List.of(
                new Column("id", SqlDataType.INTEGER, false, null, false, 0),
                new Column("name", SqlDataType.VARCHAR, true, "anon", false, 1),
                new Column("score", SqlDataType.DOUBLE, true, null, false, 2)
        );

        TableDescriptor desc = adapter.toTableDescriptor("ns", "mytable", cols, registry);
        assertThat(desc.table()).isEqualTo("mytable");
        assertThat(desc.columns()).hasSize(3);
    }

    @Test
    void toTableDescriptor_preservesColumnNames() {
        List<Column> cols = List.of(
                new Column("alpha", SqlDataType.INTEGER, false, null, false, 0),
                new Column("beta", SqlDataType.TEXT, true, null, false, 1)
        );

        TableDescriptor desc = adapter.toTableDescriptor("ns", "t", cols, registry);
        assertThat(desc.columns().get(0).name()).isEqualTo("alpha");
        assertThat(desc.columns().get(1).name()).isEqualTo("beta");
    }
}
