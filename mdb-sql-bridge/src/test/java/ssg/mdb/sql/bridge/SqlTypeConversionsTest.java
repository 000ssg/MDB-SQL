package ssg.mdb.sql.bridge;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import ssg.mdb.api.ColumnDescriptor;
import ssg.mdb.api.ColumnType;
import ssg.pex.sql.ast.SqlSupport.SqlDataType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.*;

/**
 * Unit tests for {@link SqlTypeConversions} — bidirectional type mappings between
 * PEX-SQL value types and MDB storage types.
 */
class SqlTypeConversionsTest {

    // -------------------------------------------------------------------------
    // DATE ↔ LONG (epoch days)
    // -------------------------------------------------------------------------

    @Test
    void dateToLong_localDate() {
        LocalDate date = LocalDate.of(2024, 1, 15);
        long epochDay = SqlTypeConversions.dateToLong(date);
        assertThat(epochDay).isEqualTo(date.toEpochDay());
    }

    @Test
    void dateToLong_longPassthrough() {
        long val = 19738L;
        assertThat(SqlTypeConversions.dateToLong(val)).isEqualTo(val);
    }

    @Test
    void dateToLong_integerUpcast() {
        assertThat(SqlTypeConversions.dateToLong(100)).isEqualTo(100L);
    }

    @Test
    void dateToLong_string() {
        assertThat(SqlTypeConversions.dateToLong("2024-01-15"))
                .isEqualTo(LocalDate.of(2024, 1, 15).toEpochDay());
    }

    @Test
    void dateToLong_null() {
        assertThat(SqlTypeConversions.dateToLong(null)).isEqualTo(0L);
    }

    @Test
    void dateToLong_unsupportedType_throws() {
        assertThatThrownBy(() -> SqlTypeConversions.dateToLong(3.14))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void longToDate_roundtrip() {
        LocalDate original = LocalDate.of(2023, 6, 15);
        long epochDay = original.toEpochDay();
        assertThat(SqlTypeConversions.longToDate(epochDay)).isEqualTo(original);
    }

    // -------------------------------------------------------------------------
    // TIMESTAMP ↔ LONG (epoch ms)
    // -------------------------------------------------------------------------

    @Test
    void timestampToLong_localDateTime() {
        LocalDateTime dt = LocalDateTime.of(2024, 3, 14, 15, 9, 26);
        long ms = SqlTypeConversions.timestampToLong(dt);
        assertThat(ms).isEqualTo(
                dt.toEpochSecond(java.time.ZoneOffset.UTC) * 1000L);
    }

    @Test
    void timestampToLong_longPassthrough() {
        assertThat(SqlTypeConversions.timestampToLong(1_700_000_000_000L)).isEqualTo(1_700_000_000_000L);
    }

    @Test
    void timestampToLong_integerUpcast() {
        assertThat(SqlTypeConversions.timestampToLong(5000)).isEqualTo(5000L);
    }

    @Test
    void timestampToLong_string() {
        LocalDateTime dt = LocalDateTime.of(2024, 1, 1, 0, 0, 0);
        long expected = dt.toEpochSecond(java.time.ZoneOffset.UTC) * 1000L;
        assertThat(SqlTypeConversions.timestampToLong("2024-01-01T00:00:00")).isEqualTo(expected);
    }

    @Test
    void timestampToLong_null() {
        assertThat(SqlTypeConversions.timestampToLong(null)).isEqualTo(0L);
    }

    @Test
    void longToTimestamp_roundtrip() {
        LocalDateTime original = LocalDateTime.of(2023, 6, 15, 12, 30, 45);
        long ms = SqlTypeConversions.timestampToLong(original);
        assertThat(SqlTypeConversions.longToTimestamp(ms)).isEqualTo(original);
    }

    // -------------------------------------------------------------------------
    // TIME ↔ LONG (ms since midnight)
    // -------------------------------------------------------------------------

    @Test
    void timeToLong_localTime() {
        LocalTime t = LocalTime.of(10, 30, 15);
        long ms = SqlTypeConversions.timeToLong(t);
        assertThat(ms).isEqualTo(t.toNanoOfDay() / 1_000_000L);
    }

    @Test
    void timeToLong_longPassthrough() {
        assertThat(SqlTypeConversions.timeToLong(12_345_000L)).isEqualTo(12_345_000L);
    }

    @Test
    void timeToLong_integerUpcast() {
        assertThat(SqlTypeConversions.timeToLong(1000)).isEqualTo(1000L);
    }

    @Test
    void timeToLong_string() {
        LocalTime t = LocalTime.of(8, 0, 0);
        assertThat(SqlTypeConversions.timeToLong("08:00:00"))
                .isEqualTo(t.toNanoOfDay() / 1_000_000L);
    }

    @Test
    void timeToLong_null() {
        assertThat(SqlTypeConversions.timeToLong(null)).isEqualTo(0L);
    }

    @Test
    void longToTime_roundtrip() {
        LocalTime original = LocalTime.of(14, 30, 59);
        long ms = SqlTypeConversions.timeToLong(original);
        assertThat(SqlTypeConversions.longToTime(ms)).isEqualTo(original);
    }

    // -------------------------------------------------------------------------
    // toMdbValue — PEX → MDB conversions
    // -------------------------------------------------------------------------

    @Test
    void toMdbValue_null_returnsDefault() {
        ColumnDescriptor col = ColumnDescriptor.builder("v", ColumnType.INT)
                .nullable(true)
                .defaultValue(42)
                .build();
        assertThat(SqlTypeConversions.toMdbValue(null, col)).isEqualTo(42);
    }

    @Test
    void toMdbValue_null_withNullDefault() {
        ColumnDescriptor col = ColumnDescriptor.builder("v", ColumnType.INT)
                .nullable(true)
                .build();
        assertThat(SqlTypeConversions.toMdbValue(null, col)).isNull();
    }

    @Test
    void toMdbValue_text() {
        ColumnDescriptor col = ColumnDescriptor.builder("name", ColumnType.TEXT).build();
        assertThat(SqlTypeConversions.toMdbValue("hello", col)).isEqualTo("hello");
    }

    @Test
    void toMdbValue_textFromNonString() {
        ColumnDescriptor col = ColumnDescriptor.builder("name", ColumnType.TEXT).build();
        assertThat(SqlTypeConversions.toMdbValue(42, col)).isEqualTo("42");
    }

    @Test
    void toMdbValue_int() {
        ColumnDescriptor col = ColumnDescriptor.builder("n", ColumnType.INT).build();
        assertThat(SqlTypeConversions.toMdbValue(42L, col)).isEqualTo(42);
    }

    @Test
    void toMdbValue_long() {
        ColumnDescriptor col = ColumnDescriptor.builder("n", ColumnType.LONG).build();
        assertThat(SqlTypeConversions.toMdbValue(42, col)).isEqualTo(42L);
    }

    @Test
    void toMdbValue_double() {
        ColumnDescriptor col = ColumnDescriptor.builder("n", ColumnType.DOUBLE).build();
        assertThat(SqlTypeConversions.toMdbValue(3, col)).isEqualTo(3.0);
    }

    @Test
    void toMdbValue_boolean() {
        ColumnDescriptor col = ColumnDescriptor.builder("flag", ColumnType.BOOLEAN).build();
        assertThat(SqlTypeConversions.toMdbValue(true, col)).isEqualTo(true);
        assertThat(SqlTypeConversions.toMdbValue(1, col)).isEqualTo(true);
        assertThat(SqlTypeConversions.toMdbValue(0, col)).isEqualTo(false);
    }

    @Test
    void toMdbValue_decimal() {
        ColumnDescriptor col = ColumnDescriptor.builder("price", ColumnType.DECIMAL).build();
        Object result = SqlTypeConversions.toMdbValue(new BigDecimal("9.99"), col);
        assertThat(result).isInstanceOf(BigDecimal.class);
        assertThat(((BigDecimal) result).compareTo(new BigDecimal("9.99"))).isEqualTo(0);
    }

    @Test
    void toMdbValue_byteArray() {
        ColumnDescriptor col = ColumnDescriptor.builder("data", ColumnType.BYTE_ARRAY).build();
        byte[] bytes = new byte[]{1, 2, 3};
        assertThat(SqlTypeConversions.toMdbValue(bytes, col)).isEqualTo(bytes);
    }

    // -------------------------------------------------------------------------
    // toPexValue — MDB → PEX conversions
    // -------------------------------------------------------------------------

    @Test
    void toPexValue_null_returnsNull() {
        assertThat(SqlTypeConversions.toPexValue(null, SqlDataType.INTEGER)).isNull();
    }

    @Test
    void toPexValue_integer() {
        assertThat(SqlTypeConversions.toPexValue(42L, SqlDataType.INTEGER)).isEqualTo(42);
    }

    @Test
    void toPexValue_bigint() {
        assertThat(SqlTypeConversions.toPexValue(42, SqlDataType.BIGINT)).isEqualTo(42L);
    }

    @Test
    void toPexValue_double() {
        assertThat(SqlTypeConversions.toPexValue(3, SqlDataType.DOUBLE)).isEqualTo(3.0);
    }

    @Test
    void toPexValue_varchar() {
        assertThat(SqlTypeConversions.toPexValue("hello", SqlDataType.VARCHAR)).isEqualTo("hello");
    }

    @Test
    void toPexValue_text() {
        assertThat(SqlTypeConversions.toPexValue(42, SqlDataType.TEXT)).isEqualTo("42");
    }

    @Test
    void toPexValue_boolean() {
        assertThat(SqlTypeConversions.toPexValue(true, SqlDataType.BOOLEAN)).isEqualTo(true);
        assertThat(SqlTypeConversions.toPexValue(1, SqlDataType.BOOLEAN)).isEqualTo(true);
        assertThat(SqlTypeConversions.toPexValue(0, SqlDataType.BOOLEAN)).isEqualTo(false);
    }

    @Test
    void toPexValue_date_fromLong() {
        LocalDate original = LocalDate.of(2024, 1, 15);
        long epochDay = original.toEpochDay();
        Object result = SqlTypeConversions.toPexValue(epochDay, SqlDataType.DATE);
        assertThat(result).isEqualTo(original);
    }

    @Test
    void toPexValue_date_passthrough() {
        LocalDate d = LocalDate.of(2024, 3, 1);
        assertThat(SqlTypeConversions.toPexValue(d, SqlDataType.DATE)).isEqualTo(d);
    }

    @Test
    void toPexValue_timestamp_fromLong() {
        LocalDateTime original = LocalDateTime.of(2024, 6, 15, 10, 30, 0);
        long ms = SqlTypeConversions.timestampToLong(original);
        Object result = SqlTypeConversions.toPexValue(ms, SqlDataType.TIMESTAMP);
        assertThat(result).isEqualTo(original);
    }

    @Test
    void toPexValue_decimal_fromString() {
        Object result = SqlTypeConversions.toPexValue("9.99", SqlDataType.DECIMAL);
        assertThat(result).isInstanceOf(BigDecimal.class);
    }

    @Test
    void toPexValue_blob_fromBytes() {
        byte[] bytes = new byte[]{10, 20, 30};
        assertThat(SqlTypeConversions.toPexValue(bytes, SqlDataType.BLOB)).isEqualTo(bytes);
    }

    @Test
    void toPexValue_blob_fromString() {
        Object result = SqlTypeConversions.toPexValue("data", SqlDataType.BLOB);
        assertThat(result).isInstanceOf(byte[].class);
    }
}
