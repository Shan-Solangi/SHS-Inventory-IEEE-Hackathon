package com.inventory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.table.DefaultTableModel;
import org.sqlite.SQLiteConfig;

/** SQLite access (the only class that talks JDBC). */
final class Db {
    private static String url;
    private static SQLiteConfig config;

    private Db() {}

    static void init(String path) throws SQLException {
        url = "jdbc:sqlite:" + path;
        config = new SQLiteConfig();
        config.enforceForeignKeys(true);
        config.setBusyTimeout(5000);
        config.setTransactionMode(SQLiteConfig.TransactionMode.IMMEDIATE);
        try (Connection c = get(); Statement st = c.createStatement()) {
            for (String s : Schema.STATEMENTS) st.execute(s);
        }
    }

    static Connection get() throws SQLException {
        return config.createConnection(url);
    }

    private static PreparedStatement prepare(Connection c, String sql, Object... args) throws SQLException {
        PreparedStatement ps = c.prepareStatement(sql);
        for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
        return ps;
    }

    /** Rows as maps (column label -> value). */
    static List<Map<String, Object>> query(String sql, Object... args) {
        try (Connection c = get()) {
            return query(c, sql, args);
        } catch (SQLException e) {
            throw new AppException(e);
        }
    }

    static List<Map<String, Object>> query(Connection c, String sql, Object... args) throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        try (PreparedStatement ps = prepare(c, sql, args); ResultSet rs = ps.executeQuery()) {
            ResultSetMetaData md = rs.getMetaData();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                for (int i = 1; i <= md.getColumnCount(); i++) row.put(md.getColumnLabel(i), rs.getObject(i));
                out.add(row);
            }
        }
        return out;
    }

    static Map<String, Object> one(String sql, Object... args) {
        List<Map<String, Object>> r = query(sql, args);
        return r.isEmpty() ? null : r.get(0);
    }

    static Map<String, Object> one(Connection c, String sql, Object... args) throws SQLException {
        List<Map<String, Object>> r = query(c, sql, args);
        return r.isEmpty() ? null : r.get(0);
    }

    static Object scalar(String sql, Object... args) {
        Map<String, Object> r = one(sql, args);
        return r == null ? null : r.values().iterator().next();
    }

    static Object scalar(Connection c, String sql, Object... args) throws SQLException {
        Map<String, Object> r = one(c, sql, args);
        return r == null ? null : r.values().iterator().next();
    }

    static long num(Object o) {
        return o == null ? 0 : ((Number) o).longValue();
    }

    static double dbl(Object o) {
        return o == null ? 0 : ((Number) o).doubleValue();
    }

    /** Read-only table model for a query. */
    static DefaultTableModel model(String sql, Object... args) {
        try (Connection c = get(); PreparedStatement ps = prepare(c, sql, args); ResultSet rs = ps.executeQuery()) {
            ResultSetMetaData md = rs.getMetaData();
            int n = md.getColumnCount();
            String[] cols = new String[n];
            for (int i = 0; i < n; i++) cols[i] = md.getColumnLabel(i + 1);
            List<Object[]> rows = new ArrayList<>();
            while (rs.next()) {
                Object[] r = new Object[n];
                for (int i = 0; i < n; i++) r[i] = rs.getObject(i + 1);
                rows.add(r);
            }
            return Ui.model(cols, rows);
        } catch (SQLException e) {
            throw new AppException(e);
        }
    }

    static int exec(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement ps = prepare(c, sql, args)) {
            return ps.executeUpdate();
        }
    }

    static long insert(Connection c, String sql, Object... args) throws SQLException {
        exec(c, sql, args);
        return num(scalar(c, "SELECT last_insert_rowid()"));
    }

    interface Work {
        void run(Connection c) throws Exception;
    }

    /** Run work in one atomic transaction; rolls back on any failure. */
    static void tx(Work w) {
        try (Connection c = get()) {
            c.setAutoCommit(false);
            try {
                w.run(c);
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            }
        } catch (AppException e) {
            throw e;
        } catch (Exception e) {
            throw new AppException(e);
        }
    }

    static long stock(Connection c, long productId) throws SQLException {
        return num(scalar(c, "SELECT COALESCE(SUM(quantity),0) FROM stock_movements WHERE owner_id=? AND product_id=?",
            Session.ownerId, productId));
    }

    static void movement(Connection c, long productId, String type, long qty, String date,
                         String refType, Object refId, String notes) throws SQLException {
        exec(c, "INSERT INTO stock_movements(owner_id,product_id,movement_type,quantity,reference_type,reference_id,movement_date,notes)"
                + " VALUES(?,?,?,?,?,?,?,?)",
            Session.ownerId, productId, type, qty, refType, refId == null ? null : String.valueOf(refId), date, notes);
    }

    /** Append-only audit row inside the caller's transaction. */
    static void audit(Connection c, String action, String entity, Object entityId, String oldJson, String newJson)
            throws SQLException {
        exec(c, "INSERT INTO audit_log(owner_id,user_id,action,entity_type,entity_id,old_values,new_values) VALUES(?,?,?,?,?,?,?)",
            Session.ownerId, Session.userId, action, entity, entityId, oldJson, newJson);
    }

    /** Tiny JSON object builder for audit values: json("k", v, "k2", v2). */
    static String json(Object... kv) {
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i + 1 < kv.length; i += 2) {
            if (i > 0) sb.append(", ");
            sb.append('"').append(kv[i]).append("\": ");
            Object v = kv[i + 1];
            if (v == null) sb.append("null");
            else if (v instanceof Number || v instanceof Boolean) sb.append(v);
            else sb.append('"').append(v.toString().replace("\\", "\\\\").replace("\"", "\\\"")).append('"');
        }
        return sb.append('}').toString();
    }
}
