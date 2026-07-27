package ssg.mdb.sql.bridge;

import ssg.mdb.api.ColumnDescriptor;
import ssg.mdb.api.ColumnType;
import ssg.pex.sql.ast.SqlSupport.SqlDataType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/**
 * Bidirectional conversions between PEX-SQL value types and MDB storage types.
 *
 * <ul>
 *   <li>DATE  ↔ LONG  : epoch days via {@link LocalDate#toEpochDay()}</li>
 *   <li>TIMESTAMP ↔ LONG : epoch milliseconds</li>
 *   <li>TIME  ↔ LONG  : milliseconds since midnight</li>
 * </ul>
 */
public final class SqlTypeConversions {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final DateTimeFormatter DATETIME_FMT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ISO_LOCAL_TIME;

    private SqlTypeConversions() {}

    // ---- DATE ↔ LONG (epoch days) ----------------------------------------

    public static long dateToLong(Object value) {
        return switch (value) {
            case LocalDate ld -> ld.toEpochDay();
            case Long l -> l;
            case Integer i -> (long) i;
            case String s -> LocalDate.parse(s, DATE_FMT).toEpochDay();
            case null -> 0L;
            default -> throw new IllegalArgumentException("Cannot convert to date: " + value.getClass());
        };
    }

    public static LocalDate longToDate(long epochDay) {
        return LocalDate.ofEpochDay(epochDay);
    }

    // ---- TIMESTAMP ↔ LONG (epoch ms) -------------------------------------

    public static long timestampToLong(Object value) {
        return switch (value) {
            case LocalDateTime ldt ->
                    ldt.toEpochSecond(java.time.ZoneOffset.UTC) * 1000L
                    + ldt.getNano() / 1_000_000L;
            case Long l -> l;
            case Integer i -> (long) i;
            case String s -> {
                LocalDateTime ldt = LocalDateTime.parse(s, DATETIME_FMT);
                yield ldt.toEpochSecond(java.time.ZoneOffset.UTC) * 1000L
                      + ldt.getNano() / 1_000_000L;
            }
            case null -> 0L;
            default -> throw new IllegalArgumentException("Cannot convert to timestamp: " + value.getClass());
        };
    }

    public static LocalDateTime longToTimestamp(long epochMs) {
        long secs = epochMs / 1000L;
        int nanos = (int) ((epochMs % 1000L) * 1_000_000L);
        return LocalDateTime.ofEpochSecond(secs, nanos, java.time.ZoneOffset.UTC);
    }

    // ---- TIME ↔ LONG (ms since midnight) ---------------------------------

    public static long timeToLong(Object value) {
        return switch (value) {
            case LocalTime lt -> lt.toNanoOfDay() / 1_000_000L;
            case Long l -> l;
            case Integer i -> (long) i;
            case String s -> {
                LocalTime lt = LocalTime.parse(s, TIME_FMT);
                yield lt.toNanoOfDay() / 1_000_000L;
            }
            case null -> 0L;
            default -> throw new IllegalArgumentException("Cannot convert to time: " + value.getClass());
        };
    }

    public static LocalTime longToTime(long msOfDay) {
        return LocalTime.ofNanoOfDay(msOfDay * 1_000_000L);
    }

    // ---- PEX → MDB --------------------------------------------------------

    /**
     * Converts a PEX-SQL row value to the corresponding MDB storage type based on
     * the target {@link ColumnDescriptor}.
     */
    public static Object toMdbValue(Object pexValue, ColumnDescriptor col) {
        if (pexValue == null) {
            return col.defaultValue();
        }
        return switch (col.type()) {
            case TEXT -> pexValue instanceof String s ? s : pexValue.toString();
            case CHAR -> {
                String s = pexValue instanceof String str ? str : pexValue.toString();
                yield s.isEmpty() ? '\0' : s.charAt(0);
            }
            case BYTE -> switch (pexValue) {
                case Number n -> n.byteValue();
                default -> Byte.parseByte(pexValue.toString());
            };
            case INT -> switch (pexValue) {
                case Number n -> n.intValue();
                default -> Integer.parseInt(pexValue.toString());
            };
            case LONG -> switch (pexValue) {
                case Number n -> n.longValue();
                default -> Long.parseLong(pexValue.toString());
            };
            case DOUBLE -> switch (pexValue) {
                case Number n -> n.doubleValue();
                default -> Double.parseDouble(pexValue.toString());
            };
            case BOOLEAN -> switch (pexValue) {
                case Boolean b -> b;
                case Number n -> n.intValue() != 0;
                default -> Boolean.parseBoolean(pexValue.toString());
            };
            case DECIMAL -> switch (pexValue) {
                case BigDecimal bd -> bd;
                case Number n -> BigDecimal.valueOf(n.doubleValue());
                default -> new BigDecimal(pexValue.toString());
            };
            case REFERENCE -> switch (pexValue) {
                case Number n -> n.longValue();
                default -> Long.parseLong(pexValue.toString());
            };
            case BYTE_ARRAY -> switch (pexValue) {
                case byte[] ba -> ba;
                default -> pexValue.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            };
        };
    }

    // ---- MDB → PEX --------------------------------------------------------

    /**
     * Converts an MDB storage value to a PEX-SQL row value suitable for the given
     * {@link SqlDataType}.
     */
    public static Object toPexValue(Object mdbValue, SqlDataType sqlType) {
        if (mdbValue == null) {
            return null;
        }
        return switch (sqlType) {
            case INTEGER -> switch (mdbValue) {
                case Number n -> n.intValue();
                default -> Integer.parseInt(mdbValue.toString());
            };
            case BIGINT -> switch (mdbValue) {
                case Number n -> n.longValue();
                default -> Long.parseLong(mdbValue.toString());
            };
            case FLOAT -> switch (mdbValue) {
                case Number n -> n.floatValue();
                default -> Float.parseFloat(mdbValue.toString());
            };
            case DOUBLE -> switch (mdbValue) {
                case Number n -> n.doubleValue();
                default -> Double.parseDouble(mdbValue.toString());
            };
            case DECIMAL -> switch (mdbValue) {
                case BigDecimal bd -> bd;
                case Number n -> BigDecimal.valueOf(n.doubleValue());
                default -> new BigDecimal(mdbValue.toString());
            };
            case VARCHAR, TEXT -> mdbValue instanceof String s ? s : mdbValue.toString();
            case BOOLEAN -> switch (mdbValue) {
                case Boolean b -> b;
                case Number n -> n.intValue() != 0;
                default -> Boolean.parseBoolean(mdbValue.toString());
            };
            case DATE -> switch (mdbValue) {
                case Long l -> longToDate(l);
                case Number n -> longToDate(n.longValue());
                case LocalDate ld -> ld;
                default -> LocalDate.parse(mdbValue.toString(), DATE_FMT);
            };
            case TIMESTAMP -> switch (mdbValue) {
                case Long l -> longToTimestamp(l);
                case Number n -> longToTimestamp(n.longValue());
                case LocalDateTime ldt -> ldt;
                default -> LocalDateTime.parse(mdbValue.toString(), DATETIME_FMT);
            };
            case BLOB -> switch (mdbValue) {
                case byte[] ba -> ba;
                default -> mdbValue.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            };
        };
    }
}
