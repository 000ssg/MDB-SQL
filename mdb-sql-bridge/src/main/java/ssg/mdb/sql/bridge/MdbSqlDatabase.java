package ssg.mdb.sql.bridge;

import ssg.mdb.api.MdbException;
import ssg.mdb.api.TemporaryNamespace;
import ssg.mdb.sql.api.RowStore;
import ssg.mdb.sql.api.SchemaEditor;
import ssg.mdb.sql.api.SchemaView;
import ssg.mdb.sql.core.DefaultSqlTypeRegistry;
import ssg.mdb.tx.TransactionManager;
import ssg.pex.result.Result;
import ssg.pex.sql.ast.CreateTableNode;
import ssg.pex.sql.ast.SqlNode;
import ssg.pex.sql.ast.SqlSupport.TableConstraint;
import ssg.pex.sql.dbms.Column;
import ssg.pex.sql.dbms.InMemoryDatabase;
import ssg.pex.sql.dbms.Table;
import ssg.pex.sql.dbms.result.DmlResult;
import ssg.pex.sql.dbms.transaction.IsolationLevel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * An MDB-backed SQL database.
 *
 * <p>Extends {@link InMemoryDatabase} using the protected {@code Schema}-accepting
 * constructor so that the default schema is our {@link MdbBackedSchema}.  All table
 * access therefore goes through MDB lazy-loading and all DML mutations are mirrored
 * to the MDB column-store.</p>
 *
 * <p>Transaction demarcation is handled by {@link #beginTransaction(IsolationLevel)}
 * which creates a joined {@link SqlTransaction} spanning both MDB and PEX-SQL
 * transaction managers.</p>
 */
public class MdbSqlDatabase extends InMemoryDatabase {

    private final MdbBackedSchema mdbSchema;
    /** Secondary schema backed by the _temp namespace for temporary tables. */
    private final MdbBackedSchema tempSchema;
    private final RowStore rowStore;
    private final SchemaView schemaView;
    private final SchemaEditor schemaEditor;
    private final TransactionManager mdbTxManager;
    private final String namespace;
    private final String snapshot;

    /** Names of temporary tables created in this session (lower-case). */
    private final Set<String> tempTableNames = Collections.newSetFromMap(new ConcurrentHashMap<>());

    /**
     * Creates a new MDB-backed SQL database.
     *
     * @param rowStore      MDB row-level CRUD
     * @param schemaView    read-only view of MDB schema metadata
     * @param schemaEditor  MDB DDL operations
     * @param mdbTxManager  MDB transaction manager
     * @param namespace     MDB namespace to use as the target for all operations
     * @param snapshot      base snapshot name; use {@code ""} for live data
     */
    public MdbSqlDatabase(RowStore rowStore,
                          SchemaView schemaView,
                          SchemaEditor schemaEditor,
                          TransactionManager mdbTxManager,
                          String namespace,
                          String snapshot) {
        super(new MdbBackedSchema("public", rowStore, schemaView, schemaEditor,
                new DefaultSqlTypeRegistry(), snapshot, namespace));
        this.mdbSchema = (MdbBackedSchema) defaultSchema;
        this.tempSchema = new MdbBackedSchema("temp", rowStore, schemaView, schemaEditor,
                new DefaultSqlTypeRegistry(), snapshot, TemporaryNamespace.NAME);
        this.rowStore = rowStore;
        this.schemaView = schemaView;
        this.schemaEditor = schemaEditor;
        this.mdbTxManager = mdbTxManager;
        this.namespace = namespace;
        this.snapshot = snapshot;
    }

    // ---- Execute override --------------------------------------------------

    /**
     * Pattern for detecting {@code INSERT ... ON CONFLICT (cols) DO NOTHING} statements.
     */
    private static final Pattern ON_CONFLICT_DO_NOTHING_PATTERN = Pattern.compile(
            "(?i)ON\\s+CONFLICT\\s*\\(([^)]+)\\)\\s*DO\\s+NOTHING");

    /**
     * Early-out for {@code INSERT ... ON CONFLICT (cols) DO NOTHING}: uses the
     * hash index to detect conflicts before the dialect executor attempts the insert.
     *
     * @param sql the full INSERT ... ON CONFLICT DO NOTHING SQL string
     * @return a {@link Result} with {@code DmlResult(0)} if a conflict is detected,
     *         or {@code null} if no conflict was detected or the index is unavailable
     *         (in which case the caller should fall through to the dialect executor)
     */
    public Result<Object> tryOnConflictDoNothingEarlyOut(String sql) {
        Matcher m = ON_CONFLICT_DO_NOTHING_PATTERN.matcher(sql);
        if (!m.find()) return null;

        String colsCsv = m.group(1);
        List<String> conflictCols = List.of(colsCsv.split(",")).stream()
                .map(String::trim).toList();
        String insertPart = sql.substring(0, m.start()).trim();
        Result<Boolean> conflictCheck = checkConflictViaIndex(insertPart, conflictCols);
        if (conflictCheck != null && conflictCheck.isSuccess()
                && Boolean.TRUE.equals(conflictCheck.value())) {
            return Result.success(DmlResult.of(0));
        }
        return null; // no conflict detected or index unavailable
    }

    /**
     * Checks whether the values from {@code insertSql} conflict with existing rows
     * via the hash index on the specified conflict columns.
     *
     * @return {@link Result} with {@code true} if a conflict was detected,
     *         {@code false} if definitely no conflict, or {@code null} if unable to
     *         determine (fall through to normal execution).
     */
    private Result<Boolean> checkConflictViaIndex(String insertSql, List<String> conflictCols) {
        try {
            String upper = insertSql.toUpperCase();
            int intoIdx = upper.indexOf("INTO ");
            if (intoIdx < 0) return null;
            String afterInto = insertSql.substring(intoIdx + 5).trim();
            String tableName = afterInto.split("[\\s(]")[0];

            Table table = defaultSchema.getTable(tableName);
            if (!(table instanceof TrackingTable tt)) return null;

            // Parse INSERT columns and values (simple single-row VALUES clause)
            int openParen = upper.indexOf('(', intoIdx + 5);
            int closeParen = upper.indexOf(')', openParen + 1);
            if (openParen < 0 || closeParen < 0) return null;
            String colsPart = insertSql.substring(openParen + 1, closeParen);
            List<String> insertCols = List.of(colsPart.split(",")).stream()
                    .map(String::trim).toList();

            int valuesIdx = upper.indexOf("VALUES");
            if (valuesIdx < 0) return null;
            int vOpenParen = upper.indexOf('(', valuesIdx);
            int vCloseParen = upper.lastIndexOf(')');
            if (vOpenParen < 0 || vCloseParen <= vOpenParen) return null;
            String valsPart = insertSql.substring(vOpenParen + 1, vCloseParen);
            List<String> rawVals = splitValues(valsPart);
            if (rawVals.size() != insertCols.size()) return null;

            // Check the first conflict column against the hash index
            for (String conflictCol : conflictCols) {
                int colPos = -1;
                for (int i = 0; i < insertCols.size(); i++) {
                    if (insertCols.get(i).equalsIgnoreCase(conflictCol)) {
                        colPos = i;
                        break;
                    }
                }
                if (colPos < 0) return null;
                Object val = parseValue(rawVals.get(colPos));
                List<Long> hits = tt.lookupByIndex(conflictCol, val);
                if (hits == null) return null; // index not available, fall through
                if (!hits.isEmpty()) return Result.success(Boolean.TRUE);
            }
            return Result.success(Boolean.FALSE);
        } catch (Exception e) {
            return null; // any parse failure → fall through to normal execution
        }
    }

    /** Splits a comma-separated values string, respecting single-quoted strings. */
    private static List<String> splitValues(String valsPart) {
        List<String> result = new ArrayList<>();
        int depth = 0;
        boolean inQuote = false;
        StringBuilder cur = new StringBuilder();
        for (char c : valsPart.toCharArray()) {
            if (c == '\'' && depth == 0) {
                inQuote = !inQuote;
                cur.append(c);
            } else if (!inQuote && c == '(') {
                depth++;
                cur.append(c);
            } else if (!inQuote && c == ')') {
                depth--;
                cur.append(c);
            } else if (!inQuote && depth == 0 && c == ',') {
                result.add(cur.toString().trim());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        if (!cur.isEmpty()) result.add(cur.toString().trim());
        return result;
    }

    /** Parses a single SQL literal value into a Java object. */
    private static Object parseValue(String raw) {
        String v = raw.trim();
        if (v.equalsIgnoreCase("NULL")) return null;
        if (v.startsWith("'") && v.endsWith("'")) return v.substring(1, v.length() - 1);
        // Try Long first — PEX stores integer literals as Long internally
        try { return Long.parseLong(v); } catch (NumberFormatException ignored) {}
        try { return Double.parseDouble(v); } catch (NumberFormatException ignored) {}
        return v;
    }

    /**
     * Executes a pre-parsed SQL node. Before dispatching to the PEX executors the
     * schema is interrogated so that any tables mentioned in the statement are
     * lazily loaded from MDB into the in-memory schema.
     *
     * <p>If the node is a {@link CreateTableNode} with {@code isTemporary() == true},
     * the table is created in the {@code _temp} namespace and registered in the main
     * schema so that subsequent DML statements can reference it by name.</p>
     */
    @Override
    public Result<Object> execute(SqlNode node) {
        if (node instanceof CreateTableNode ct) {
            if (ct.isTemporary()) {
                return executeCreateTempTable(ct);
            }
            // FK guard: permanent table must not reference a _temp table
            Result<Object> fkCheck = checkFkConstraints(ct);
            if (fkCheck != null) return fkCheck;
        }
        // PEX executors resolve tables through defaultSchema.getTable(), which is
        // our MdbBackedSchema.  Lazy loading happens automatically inside getTable().
        return super.execute(node);
    }

    /**
     * Checks that no FK constraint in a permanent CREATE TABLE references a temp table.
     * Returns a failure Result if blocked, {@code null} if all checks pass.
     */
    private Result<Object> checkFkConstraints(CreateTableNode ct) {
        for (var constraint : ct.constraints()) {
            if (constraint instanceof ssg.pex.sql.ast.SqlSupport.ForeignKeyConstraint fk) {
                if (tempTableNames.contains(fk.refTable().toLowerCase())) {
                    return Result.failure("SQL_ERROR",
                            "Foreign key from permanent table '" + ct.tableName() +
                            "' to temporary table '" + fk.refTable() + "' is not allowed");
                }
            }
        }
        return null;
    }

    /**
     * Creates a temporary table in the {@code _temp} MDB namespace and registers it
     * in the main (public) schema so that all subsequent SQL statements can reference
     * the table without any prefix.
     */
    private Result<Object> executeCreateTempTable(CreateTableNode ct) {
        try {
            String name = ct.tableName().toLowerCase();

            // FK guard: block FK from permanent → _temp declared inline in temp table constraints
            // (reverse direction is fine: temp → permanent).
            // Note: permanent→temp FK check is done in MdbDdlBridge for tables created in _temp
            // namespace.  Here we just check if the *current* table's constraints reference an
            // already-existing permanent table that is declared as FK source from a permanent table.
            // The main guard (permanent references temp) is in MdbDdlBridge.addTable() below.

            if (defaultSchema.hasTable(name)) {
                if (ct.ifNotExists()) return Result.success(null);
                return Result.failure("SQL_ERROR", "Table already exists: " + ct.tableName());
            }

            // Build columns
            var columns = new ArrayList<Column>();
            var constraints = new ArrayList<TableConstraint>(ct.constraints());
            for (int i = 0; i < ct.columns().size(); i++) {
                var def = ct.columns().get(i);
                columns.add(new Column(def.name(), def.dataType(), def.nullable(),
                        def.defaultValue(), def.autoIncrement(), i));
                if (def.primaryKey()) {
                    constraints.add(new ssg.pex.sql.ast.SqlSupport.PrimaryKeyConstraint(
                            java.util.List.of(def.name())));
                }
            }

            // Create in _temp schema (MdbBackedSchema will persist descriptor + route rows there)
            Table tempTable = new Table(ct.tableName(), columns, constraints);
            tempSchema.addTable(tempTable);
            tempTableNames.add(name);

            // Also register the TrackingTable from tempSchema into the public schema so that
            // DML/SELECT statements resolve it via defaultSchema.getTable().
            Table tracked = tempSchema.getTable(ct.tableName());
            if (tracked != null) {
                // Add directly to super (bypasses MdbBackedSchema.addTable which would create
                // a duplicate in the regular namespace).
                super.defaultSchema.addTable(tracked);
            }

            return Result.success(null);
        } catch (Exception e) {
            return Result.failure("SQL_ERROR", "Failed to create temp table: " + e.getMessage(), e);
        }
    }

    // ---- Batch execution ---------------------------------------------------

    /**
     * Executes a parameterised INSERT template against a stream of parameter arrays,
     * delegating to PEX's {@code InMemoryDatabase.executeBatch} which parses the
     * template once and streams rows lazily through the execution pipeline.
     *
     * @param template a SQL template with {@code ?} placeholders, e.g.
     *                 {@code "INSERT INTO t (a, b) VALUES (?, ?)"}
     * @param rows     stream of parameter arrays; each array length must match the
     *                 placeholder count in the template
     * @return total number of rows inserted
     */
    public int executeBatch(String template, Stream<Object[]> rows) {
        return super.executeBatch(template, rows);
    }

    /**
     * Convenience overload that accepts a {@link List} instead of a {@link Stream}.
     *
     * @param template SQL template with {@code ?} placeholders
     * @param rows     list of parameter arrays
     * @return total number of rows inserted
     */
    public int executeBatch(String template, List<Object[]> rows) {
        return super.executeBatch(template, rows);
    }

    // ---- Transaction management --------------------------------------------

    /**
     * Begins a new transaction that is coordinated across both MDB and PEX-SQL.
     *
     * <p>A unique session ID is generated for the PEX transaction manager so that
     * multiple concurrent transactions can be active simultaneously.  The MDB
     * transaction carries its own private snapshot name via {@code txSnapshot()}.</p>
     *
     * @param level the isolation level (note: MDB always uses MVCC semantics;
     *              the PEX level controls in-memory change-log behaviour)
     * @return a {@link SqlTransaction} wrapping both transaction handles
     */
    public SqlTransaction beginTransaction(IsolationLevel level) {
        String sessionId = "mdb-sql-" + UUID.randomUUID();
        ssg.mdb.tx.Transaction mdbTx;
        try {
            mdbTx = mdbTxManager.begin(sessionId);
        } catch (MdbException e) {
            throw new RuntimeException("Failed to begin MDB transaction", e);
        }
        transactionManager().begin(sessionId, level);
        return new SqlTransaction(mdbTxManager, transactionManager(), mdbTx, sessionId, level);
    }

    // ---- Accessors ---------------------------------------------------------

    /**
     * Drops all temporary tables created in this session from both the in-memory
     * schema and the {@code _temp} MDB namespace.  Called on COMMIT or ROLLBACK.
     */
    public void cleanupTempTables() {
        for (String name : tempTableNames) {
            // Remove from public schema (in-memory only — table lives in _temp, not public ns)
            if (mdbSchema.hasTable(name)) {
                mdbSchema.removeFromMemoryOnly(name);
            }
            // Remove from temp schema (includes MDB dropTable call for _temp namespace)
            if (tempSchema.hasTable(name)) {
                tempSchema.removeTable(name);
            }
        }
        tempTableNames.clear();
    }

    /** Returns an unmodifiable view of temp table names active in this session. */
    public Set<String> tempTableNames() {
        return Collections.unmodifiableSet(tempTableNames);
    }

    public MdbBackedSchema mdbSchema() { return mdbSchema; }
    public MdbBackedSchema tempBackedSchema() { return tempSchema; }
    public RowStore rowStore() { return rowStore; }
    public SchemaView schemaView() { return schemaView; }
    public SchemaEditor schemaEditor() { return schemaEditor; }
    public TransactionManager mdbTxManager() { return mdbTxManager; }
    public String namespace() { return namespace; }
    public String snapshot() { return snapshot; }
}
