package ssg.mdb.sql.server;

import ssg.mdb.api.ColumnType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public final class PgTypeMapper {

    public static final int OID_BOOL = 16;
    public static final int OID_BYTEA = 17;
    public static final int OID_INT8 = 20;
    public static final int OID_INT4 = 23;
    public static final int OID_TEXT = 25;
    public static final int OID_FLOAT8 = 701;
    public static final int OID_VARCHAR = 1043;
    public static final int OID_DATE = 1082;
    public static final int OID_TIMESTAMP = 1114;
    public static final int OID_NUMERIC = 1700;

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSSSSS");

    private PgTypeMapper() {}

    public static int toOid(ColumnType type, String sqlTypeName) {
        if (type == null) {
            if (sqlTypeName == null) return OID_TEXT;
            return toOidBySqlTypeName(sqlTypeName);
        }
        return switch (type) {
            case BOOLEAN -> OID_BOOL;
            case BYTE, INT -> OID_INT4;
            case LONG, REFERENCE -> OID_INT8;
            case DOUBLE -> OID_FLOAT8;
            case TEXT -> sqlTypeName != null ? toOidBySqlTypeName(sqlTypeName) : OID_TEXT;
            case DECIMAL -> OID_NUMERIC;
            case BYTE_ARRAY -> OID_BYTEA;
            case CHAR -> OID_TEXT;
        };
    }

    private static int toOidBySqlTypeName(String name) {
        return switch (name.toUpperCase()) {
            case "BOOLEAN", "BOOL" -> OID_BOOL;
            case "INTEGER", "INT", "INT4" -> OID_INT4;
            case "BIGINT", "INT8" -> OID_INT8;
            case "DOUBLE", "DOUBLE PRECISION", "FLOAT8", "FLOAT" -> OID_FLOAT8;
            case "TEXT" -> OID_TEXT;
            case "VARCHAR", "CHARACTER VARYING" -> OID_VARCHAR;
            case "DATE" -> OID_DATE;
            case "TIMESTAMP", "TIMESTAMP WITHOUT TIME ZONE" -> OID_TIMESTAMP;
            case "NUMERIC", "DECIMAL" -> OID_NUMERIC;
            case "BYTEA" -> OID_BYTEA;
            default -> OID_TEXT;
        };
    }

    public static String formatValue(Object value, int oid) {
        if (value == null) return null;
        return switch (oid) {
            case OID_BOOL -> value instanceof Boolean b ? (b ? "t" : "f") : value.toString();
            case OID_DATE -> value instanceof LocalDate d ? d.format(DATE_FMT) : value.toString();
            case OID_TIMESTAMP -> value instanceof LocalDateTime dt ? dt.format(TS_FMT) : value.toString();
            case OID_NUMERIC -> value instanceof BigDecimal bd ? bd.toPlainString() : value.toString();
            default -> value.toString();
        };
    }

    public static Object parseValue(String text, int oid) {
        if (text == null) return null;
        return switch (oid) {
            case OID_BOOL -> "t".equalsIgnoreCase(text) || "true".equalsIgnoreCase(text);
            case OID_INT4 -> Integer.parseInt(text);
            case OID_INT8 -> Long.parseLong(text);
            case OID_FLOAT8 -> Double.parseDouble(text);
            case OID_DATE -> LocalDate.parse(text, DATE_FMT);
            case OID_TIMESTAMP -> LocalDateTime.parse(text, TS_FMT);
            case OID_NUMERIC -> new BigDecimal(text);
            default -> text;
        };
    }
}
