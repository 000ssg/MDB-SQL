package ssg.mdb.sql.bridge;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ssg.mdb.api.ColumnDescriptor;
import ssg.mdb.api.ColumnType;
import ssg.mdb.api.ColumnValueEncoder;
import ssg.mdb.api.FragmentSearchOp;
import ssg.mdb.api.FragmentSearchRequest;
import ssg.mdb.api.TableDescriptor;
import ssg.pex.sql.ast.SqlExpression;
import ssg.pex.sql.ast.SqlExpression.BetweenExpr;
import ssg.pex.sql.ast.SqlExpression.BinaryExpr;
import ssg.pex.sql.ast.SqlExpression.ColumnRef;
import ssg.pex.sql.ast.SqlExpression.IsNullExpr;
import ssg.pex.sql.ast.SqlExpression.LiteralExpr;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link MdbPredicateTranslator} — the MDB predicate
 * push-down translation (PEX SQL expression → {@link FragmentSearchRequest}).
 * The translator has no production callers yet (root ARCHITECTURE known
 * limitation #1); these tests pin its contract so it can be wired in.
 */
class MdbPredicateTranslatorTest {

    private static final String SNAPSHOT = "";
    private static final String NS = "public";
    private static final String TABLE = "t";

    private MdbPredicateTranslator translator;
    private TableDescriptor descriptor;

    @BeforeEach
    void setUp() {
        translator = new MdbPredicateTranslator();
        descriptor = new TableDescriptor(NS, TABLE, List.of(
                ColumnDescriptor.builder("id", ColumnType.LONG).indexed(true).build(),
                ColumnDescriptor.builder("name", ColumnType.TEXT).build() // not indexed
        ));
    }

    private Optional<FragmentSearchRequest> push(SqlExpression expr) {
        return translator.tryPush(SNAPSHOT, NS, TABLE, expr, descriptor);
    }

    private static ColumnRef col(String name) {
        return new ColumnRef(TABLE, name);
    }

    private static LiteralExpr lit(Object value) {
        return new LiteralExpr(value);
    }

    // ------------------------------------------------------------------
    // Comparison forms
    // ------------------------------------------------------------------

    @Test
    void eq_onIndexedColumn_pushesContaining() {
        FragmentSearchRequest req = push(new BinaryExpr(col("id"), "=", lit(5))).orElseThrow();

        assertThat(req.snapshot()).isEqualTo(SNAPSHOT);
        assertThat(req.namespace()).isEqualTo(NS);
        assertThat(req.table()).isEqualTo(TABLE);
        assertThat(req.columns()).containsExactly("id");
        assertThat(req.op()).isEqualTo(FragmentSearchOp.CONTAINING);
        // SQL integer literal is converted to the column's MDB type (LONG)
        assertThat(req.value1()).isEqualTo(ColumnValueEncoder.encode(5L, ColumnType.LONG));
    }

    @Test
    void gt_onIndexedColumn_pushesAbove() {
        assertThat(push(new BinaryExpr(col("id"), ">", lit(3))).orElseThrow().op())
                .isEqualTo(FragmentSearchOp.ABOVE);
    }

    @Test
    void gte_onIndexedColumn_pushesAboveOrEqual() {
        assertThat(push(new BinaryExpr(col("id"), ">=", lit(3))).orElseThrow().op())
                .isEqualTo(FragmentSearchOp.ABOVE_OR_EQUAL);
    }

    @Test
    void lt_onIndexedColumn_pushesBelow() {
        assertThat(push(new BinaryExpr(col("id"), "<", lit(3))).orElseThrow().op())
                .isEqualTo(FragmentSearchOp.BELOW);
    }

    @Test
    void lte_onIndexedColumn_pushesBelowOrEqual() {
        assertThat(push(new BinaryExpr(col("id"), "<=", lit(3))).orElseThrow().op())
                .isEqualTo(FragmentSearchOp.BELOW_OR_EQUAL);
    }

    // ------------------------------------------------------------------
    // Reversed operand order (literal on the left)
    // ------------------------------------------------------------------

    @Test
    void literalOnLeft_reversesComparison() {
        // 3 > id  ==  id < 3  → BELOW
        assertThat(push(new BinaryExpr(lit(3), ">", col("id"))).orElseThrow().op())
                .isEqualTo(FragmentSearchOp.BELOW);
        // 3 < id  ==  id > 3  → ABOVE
        assertThat(push(new BinaryExpr(lit(3), "<", col("id"))).orElseThrow().op())
                .isEqualTo(FragmentSearchOp.ABOVE);
        // 3 >= id == id <= 3  → BELOW_OR_EQUAL
        assertThat(push(new BinaryExpr(lit(3), ">=", col("id"))).orElseThrow().op())
                .isEqualTo(FragmentSearchOp.BELOW_OR_EQUAL);
        // 3 <= id == id >= 3  → ABOVE_OR_EQUAL
        assertThat(push(new BinaryExpr(lit(3), "<=", col("id"))).orElseThrow().op())
                .isEqualTo(FragmentSearchOp.ABOVE_OR_EQUAL);
    }

    // ------------------------------------------------------------------
    // Non-pushable predicates
    // ------------------------------------------------------------------

    @Test
    void nonIndexedColumn_returnsEmpty() {
        assertThat(push(new BinaryExpr(col("name"), "=", lit("x")))).isEmpty();
    }

    @Test
    void missingColumn_returnsEmpty() {
        assertThat(push(new BinaryExpr(col("nope"), "=", lit(1)))).isEmpty();
    }

    @Test
    void columnVsColumn_returnsEmpty() {
        assertThat(push(new BinaryExpr(col("id"), "=", col("name")))).isEmpty();
    }

    @Test
    void unsupportedOperator_returnsEmpty() {
        assertThat(push(new BinaryExpr(col("id"), "!=", lit(1)))).isEmpty();
        assertThat(push(new BinaryExpr(col("id"), "LIKE", lit("a%")))).isEmpty();
    }

    @Test
    void nonComparisonExpression_returnsEmpty() {
        assertThat(push(new IsNullExpr(col("id"), false))).isEmpty();
    }

    // ------------------------------------------------------------------
    // AND handling
    // ------------------------------------------------------------------

    @Test
    void and_pushesLeftBranchWhenPushable() {
        FragmentSearchRequest req = push(new BinaryExpr(
                new BinaryExpr(col("id"), "=", lit(1)), "AND",
                new BinaryExpr(col("name"), "=", lit("x")))).orElseThrow();
        // left branch is pushable → it wins
        assertThat(req.columns()).containsExactly("id");
        assertThat(req.op()).isEqualTo(FragmentSearchOp.CONTAINING);
    }

    @Test
    void and_fallsBackToRightBranchWhenLeftIsNot() {
        FragmentSearchRequest req = push(new BinaryExpr(
                new BinaryExpr(col("name"), "=", lit("x")), "AND",
                new BinaryExpr(col("id"), ">=", lit(7)))).orElseThrow();
        assertThat(req.columns()).containsExactly("id");
        assertThat(req.op()).isEqualTo(FragmentSearchOp.ABOVE_OR_EQUAL);
    }

    @Test
    void and_withNoPushableBranch_returnsEmpty() {
        assertThat(push(new BinaryExpr(
                new BinaryExpr(col("name"), "=", lit("x")), "AND",
                new BinaryExpr(col("name"), "<", lit("y"))))).isEmpty();
    }

    // ------------------------------------------------------------------
    // BETWEEN
    // ------------------------------------------------------------------

    @Test
    void between_onIndexedColumn_pushesInRange() {
        FragmentSearchRequest req = push(new BetweenExpr(
                col("id"), lit(1), lit(9), false)).orElseThrow();

        assertThat(req.op()).isEqualTo(FragmentSearchOp.IN_RANGE);
        assertThat(req.columns()).containsExactly("id");
        assertThat(req.value1()).isEqualTo(ColumnValueEncoder.encode(1L, ColumnType.LONG));
        assertThat(req.value2()).isEqualTo(ColumnValueEncoder.encode(9L, ColumnType.LONG));
    }

    @Test
    void betweenNegated_returnsEmpty() {
        assertThat(push(new BetweenExpr(col("id"), lit(1), lit(9), true))).isEmpty();
    }

    @Test
    void betweenOnNonIndexedColumn_returnsEmpty() {
        assertThat(push(new BetweenExpr(col("name"), lit("a"), lit("z"), false))).isEmpty();
    }
}
