package ssg.mdb.sql.bridge;

import ssg.mdb.api.ColumnDescriptor;
import ssg.mdb.api.ColumnValueEncoder;
import ssg.mdb.api.FragmentSearchOp;
import ssg.mdb.api.FragmentSearchRequest;
import ssg.mdb.api.TableDescriptor;
import ssg.pex.sql.ast.SqlExpression;
import ssg.pex.sql.ast.SqlExpression.BetweenExpr;
import ssg.pex.sql.ast.SqlExpression.BinaryExpr;
import ssg.pex.sql.ast.SqlExpression.ColumnRef;
import ssg.pex.sql.ast.SqlExpression.LiteralExpr;

import java.util.List;
import java.util.Optional;

/**
 * Attempts to translate a PEX-SQL predicate expression into an MDB
 * {@link FragmentSearchRequest} for server-side predicate push-down.
 *
 * <p>Only predicates on <em>indexed</em> columns can be pushed.  Non-pushable
 * predicates return {@link Optional#empty()} and must be evaluated client-side.</p>
 *
 * <p>Supported forms:</p>
 * <ul>
 *   <li>{@code column = value}  → {@link FragmentSearchOp#CONTAINING}</li>
 *   <li>{@code column > value}  → {@link FragmentSearchOp#ABOVE}</li>
 *   <li>{@code column >= value} → {@link FragmentSearchOp#ABOVE_OR_EQUAL}</li>
 *   <li>{@code column < value}  → {@link FragmentSearchOp#BELOW}</li>
 *   <li>{@code column <= value} → {@link FragmentSearchOp#BELOW_OR_EQUAL}</li>
 *   <li>{@code column BETWEEN low AND high} → {@link FragmentSearchOp#IN_RANGE}</li>
 *   <li>{@code expr1 AND expr2} – pushes the first pushable branch</li>
 * </ul>
 */
public class MdbPredicateTranslator {

    public MdbPredicateTranslator() {}

    /**
     * Try to push {@code where} down to MDB.
     *
     * @return an MDB search request if a simple indexed predicate was recognised,
     *         or {@link Optional#empty()} if the predicate must be evaluated in PEX.
     */
    public Optional<FragmentSearchRequest> tryPush(String snapshot, String ns, String table,
                                                    SqlExpression where,
                                                    TableDescriptor descriptor) {
        return translate(snapshot, ns, table, where, descriptor);
    }

    // ---- Internal translation ---------------------------------------------

    private Optional<FragmentSearchRequest> translate(String snapshot, String ns, String table,
                                                       SqlExpression expr,
                                                       TableDescriptor descriptor) {
        return switch (expr) {
            case BinaryExpr bin when "AND".equalsIgnoreCase(bin.operator()) -> {
                // Try left branch first; if not pushable try right
                Optional<FragmentSearchRequest> left = translate(snapshot, ns, table, bin.left(), descriptor);
                if (left.isPresent()) yield left;
                yield translate(snapshot, ns, table, bin.right(), descriptor);
            }
            case BinaryExpr bin -> translateComparison(snapshot, ns, table, bin, descriptor);
            case BetweenExpr bet -> translateBetween(snapshot, ns, table, bet, descriptor);
            default -> Optional.empty();
        };
    }

    private Optional<FragmentSearchRequest> translateComparison(String snapshot, String ns,
                                                                  String table, BinaryExpr bin,
                                                                  TableDescriptor descriptor) {
        // Support: column OP literal  or  literal OP column
        ColumnRef colRef = null;
        LiteralExpr literal = null;
        boolean reversed = false;

        if (bin.left() instanceof ColumnRef cr && bin.right() instanceof LiteralExpr lit) {
            colRef = cr; literal = lit;
        } else if (bin.right() instanceof ColumnRef cr && bin.left() instanceof LiteralExpr lit) {
            colRef = cr; literal = lit; reversed = true;
        } else {
            return Optional.empty();
        }

        ColumnDescriptor cd = descriptor.column(colRef.column());
        if (cd == null || !cd.indexed()) {
            return Optional.empty();
        }

        // Resolve the operator BEFORE encoding: a non-pushable operator must
        // return empty even when the literal cannot be encoded for the column
        // type (e.g. LIKE 'a%' on a numeric column must not throw).
        FragmentSearchOp op = switch (bin.operator()) {
            case "=" -> FragmentSearchOp.CONTAINING;
            case ">" -> reversed ? FragmentSearchOp.BELOW : FragmentSearchOp.ABOVE;
            case ">=" -> reversed ? FragmentSearchOp.BELOW_OR_EQUAL : FragmentSearchOp.ABOVE_OR_EQUAL;
            case "<" -> reversed ? FragmentSearchOp.ABOVE : FragmentSearchOp.BELOW;
            case "<=" -> reversed ? FragmentSearchOp.ABOVE_OR_EQUAL : FragmentSearchOp.BELOW_OR_EQUAL;
            default -> null;
        };

        if (op == null) return Optional.empty();

        byte[] encoded = encodeValue(literal.value(), cd);
        return Optional.of(new FragmentSearchRequest(
                snapshot, ns, table,
                List.of(colRef.column()),
                op,
                encoded, null));
    }

    private Optional<FragmentSearchRequest> translateBetween(String snapshot, String ns,
                                                               String table, BetweenExpr bet,
                                                               TableDescriptor descriptor) {
        if (bet.negated()) return Optional.empty();
        if (!(bet.value() instanceof ColumnRef colRef)) return Optional.empty();
        if (!(bet.low() instanceof LiteralExpr low)) return Optional.empty();
        if (!(bet.high() instanceof LiteralExpr high)) return Optional.empty();

        ColumnDescriptor cd = descriptor.column(colRef.column());
        if (cd == null || !cd.indexed()) return Optional.empty();

        byte[] encodedLow = encodeValue(low.value(), cd);
        byte[] encodedHigh = encodeValue(high.value(), cd);

        return Optional.of(new FragmentSearchRequest(
                snapshot, ns, table,
                List.of(colRef.column()),
                FragmentSearchOp.IN_RANGE,
                encodedLow, encodedHigh));
    }

    private byte[] encodeValue(Object value, ColumnDescriptor cd) {
        Object mdbValue = SqlTypeConversions.toMdbValue(value, cd);
        return ColumnValueEncoder.encode(mdbValue, cd.type());
    }
}
