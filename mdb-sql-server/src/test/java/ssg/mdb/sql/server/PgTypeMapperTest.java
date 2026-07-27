package ssg.mdb.sql.server;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import ssg.mdb.api.ColumnType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.*;

/**
 * Unit tests for {@link PgTypeMapper} — ColumnType→OID mapping and value serialization.
 */
class PgTypeMapperTest {

    // -------------------------------------------------------------------------
    // toOid — ColumnType mapping
    // -------------------------------------------------------------------------

    @Test
    void toOid_boolean() {
        assertThat(PgTypeMapper.toOid(ColumnType.BOOLEAN, null)).isEqualTo(PgTypeMapper.OID_BOOL);
    }

    @Test
    void toOid_byte_int_mapToInt4() {
        assertThat(PgTypeMapper.toOid(ColumnType.BYTE, null)).isEqualTo(PgTypeMapper.OID_INT4);
        assertThat(PgTypeMapper.toOid(ColumnType.INT, null)).isEqualTo(PgTypeMapper.OID_INT4);
    }

    @Test
    void toOid_long_reference_mapToInt8() {
        assertThat(PgTypeMapper.toOid(ColumnType.LONG, null)).isEqualTo(PgTypeMapper.OID_INT8);
        assertThat(PgTypeMapper.toOid(ColumnType.REFERENCE, null)).isEqualTo(PgTypeMapper.OID_INT8);
    }

    @Test
    void toOid_double() {
        assertThat(PgTypeMapper.toOid(ColumnType.DOUBLE, null)).isEqualTo(PgTypeMapper.OID_FLOAT8);
    }

    @Test
    void toOid_decimal() {
        assertThat(PgTypeMapper.toOid(ColumnType.DECIMAL, null)).isEqualTo(PgTypeMapper.OID_NUMERIC);
    }

    @Test
    void toOid_byteArray() {
        assertThat(PgTypeMapper.toOid(ColumnType.BYTE_ARRAY, null)).isEqualTo(PgTypeMapper.OID_BYTEA);
    }

    @Test
    void toOid_char() {
        assertThat(PgTypeMapper.toOid(ColumnType.CHAR, null)).isEqualTo(PgTypeMapper.OID_TEXT);
    }

    @Test
    void toOid_text_noSqlTypeName_mapsToText() {
        assertThat(PgTypeMapper.toOid(ColumnType.TEXT, null)).isEqualTo(PgTypeMapper.OID_TEXT);
    }

    @Test
    void toOid_text_withVarcharSqlTypeName_mapsToVarchar() {
        assertThat(PgTypeMapper.toOid(ColumnType.TEXT, "VARCHAR")).isEqualTo(PgTypeMapper.OID_VARCHAR);
    }

    @Test
    void toOid_text_withDateSqlTypeName_mapsToDate() {
        assertThat(PgTypeMapper.toOid(ColumnType.TEXT, "DATE")).isEqualTo(PgTypeMapper.OID_DATE);
    }

    @Test
    void toOid_nullType_noSqlTypeName_mapsToText() {
        assertThat(PgTypeMapper.toOid(null, null)).isEqualTo(PgTypeMapper.OID_TEXT);
    }

    @Test
    void toOid_nullType_withIntegerSqlTypeName() {
        assertThat(PgTypeMapper.toOid(null, "INTEGER")).isEqualTo(PgTypeMapper.OID_INT4);
    }

    @Test
    void toOid_nullType_withBigintSqlTypeName() {
        assertThat(PgTypeMapper.toOid(null, "BIGINT")).isEqualTo(PgTypeMapper.OID_INT8);
    }

    @Test
    void toOid_nullType_withTimestampSqlTypeName() {
        assertThat(PgTypeMapper.toOid(null, "TIMESTAMP")).isEqualTo(PgTypeMapper.OID_TIMESTAMP);
    }

    @Test
    void toOid_nullType_unknownSqlTypeName_defaultsToText() {
        assertThat(PgTypeMapper.toOid(null, "UNKNOWN_TYPE")).isEqualTo(PgTypeMapper.OID_TEXT);
    }

    // -------------------------------------------------------------------------
    // formatValue — Object → String for wire protocol
    // -------------------------------------------------------------------------

    @Test
    void formatValue_null_returnsNull() {
        assertThat(PgTypeMapper.formatValue(null, PgTypeMapper.OID_TEXT)).isNull();
    }

    @Test
    void formatValue_booleanTrue() {
        assertThat(PgTypeMapper.formatValue(true, PgTypeMapper.OID_BOOL)).isEqualTo("t");
    }

    @Test
    void formatValue_booleanFalse() {
        assertThat(PgTypeMapper.formatValue(false, PgTypeMapper.OID_BOOL)).isEqualTo("f");
    }

    @Test
    void formatValue_nonBooleanForBoolOid_usesToString() {
        assertThat(PgTypeMapper.formatValue("yes", PgTypeMapper.OID_BOOL)).isEqualTo("yes");
    }

    @Test
    void formatValue_localDate() {
        LocalDate d = LocalDate.of(2024, 3, 14);
        assertThat(PgTypeMapper.formatValue(d, PgTypeMapper.OID_DATE)).isEqualTo("2024-03-14");
    }

    @Test
    void formatValue_localDateTime() {
        LocalDateTime dt = LocalDateTime.of(2024, 3, 14, 15, 9, 26, 0);
        String result = PgTypeMapper.formatValue(dt, PgTypeMapper.OID_TIMESTAMP);
        assertThat(result).startsWith("2024-03-14 15:09:26");
    }

    @Test
    void formatValue_bigDecimal() {
        BigDecimal bd = new BigDecimal("9.99");
        assertThat(PgTypeMapper.formatValue(bd, PgTypeMapper.OID_NUMERIC)).isEqualTo("9.99");
    }

    @Test
    void formatValue_defaultUsesToString() {
        assertThat(PgTypeMapper.formatValue(42, PgTypeMapper.OID_INT4)).isEqualTo("42");
        assertThat(PgTypeMapper.formatValue("hello", PgTypeMapper.OID_TEXT)).isEqualTo("hello");
    }

    // -------------------------------------------------------------------------
    // parseValue — String → Object from wire protocol
    // -------------------------------------------------------------------------

    @Test
    void parseValue_null_returnsNull() {
        assertThat(PgTypeMapper.parseValue(null, PgTypeMapper.OID_INT4)).isNull();
    }

    @Test
    void parseValue_boolTrue() {
        assertThat(PgTypeMapper.parseValue("t", PgTypeMapper.OID_BOOL)).isEqualTo(true);
        assertThat(PgTypeMapper.parseValue("true", PgTypeMapper.OID_BOOL)).isEqualTo(true);
    }

    @Test
    void parseValue_boolFalse() {
        assertThat(PgTypeMapper.parseValue("f", PgTypeMapper.OID_BOOL)).isEqualTo(false);
    }

    @Test
    void parseValue_int4() {
        assertThat(PgTypeMapper.parseValue("42", PgTypeMapper.OID_INT4)).isEqualTo(42);
    }

    @Test
    void parseValue_int8() {
        assertThat(PgTypeMapper.parseValue("9999999999", PgTypeMapper.OID_INT8)).isEqualTo(9_999_999_999L);
    }

    @Test
    void parseValue_float8() {
        assertThat(PgTypeMapper.parseValue("3.14", PgTypeMapper.OID_FLOAT8)).isEqualTo(3.14);
    }

    @Test
    void parseValue_date() {
        Object result = PgTypeMapper.parseValue("2024-03-14", PgTypeMapper.OID_DATE);
        assertThat(result).isEqualTo(LocalDate.of(2024, 3, 14));
    }

    @Test
    void parseValue_numeric() {
        Object result = PgTypeMapper.parseValue("9.99", PgTypeMapper.OID_NUMERIC);
        assertThat(result).isInstanceOf(BigDecimal.class);
        assertThat(((BigDecimal) result).compareTo(new BigDecimal("9.99"))).isEqualTo(0);
    }

    @Test
    void parseValue_defaultReturnsText() {
        assertThat(PgTypeMapper.parseValue("hello", PgTypeMapper.OID_TEXT)).isEqualTo("hello");
        assertThat(PgTypeMapper.parseValue("hello", PgTypeMapper.OID_VARCHAR)).isEqualTo("hello");
    }

    // -------------------------------------------------------------------------
    // OID constant integrity checks
    // -------------------------------------------------------------------------

    @Test
    void oidConstants_haveExpectedValues() {
        assertThat(PgTypeMapper.OID_BOOL).isEqualTo(16);
        assertThat(PgTypeMapper.OID_BYTEA).isEqualTo(17);
        assertThat(PgTypeMapper.OID_INT8).isEqualTo(20);
        assertThat(PgTypeMapper.OID_INT4).isEqualTo(23);
        assertThat(PgTypeMapper.OID_TEXT).isEqualTo(25);
        assertThat(PgTypeMapper.OID_FLOAT8).isEqualTo(701);
        assertThat(PgTypeMapper.OID_VARCHAR).isEqualTo(1043);
        assertThat(PgTypeMapper.OID_DATE).isEqualTo(1082);
        assertThat(PgTypeMapper.OID_TIMESTAMP).isEqualTo(1114);
        assertThat(PgTypeMapper.OID_NUMERIC).isEqualTo(1700);
    }
}
