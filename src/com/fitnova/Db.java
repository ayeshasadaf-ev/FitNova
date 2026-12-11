package com.fitnova;

import java.sql.*;
import java.util.*;

/** Tiny JDBC helpers so the panel APIs stay short: rows as maps, one number, update, insert. Always use "?" placeholders. */
final class Db {
    private Db() {}

    private static void bind(PreparedStatement p, Object[] args) throws SQLException {
        for (int i = 0; i < args.length; i++) {
            if (args[i] == null) p.setNull(i + 1, Types.NULL); else p.setObject(i + 1, args[i]);
        }
    }

    /** Every row as a map keyed by the column label. Timestamps become ISO-8601 text. */
    static List<Map<String, Object>> rows(Connection c, String sql, Object... args) throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        try (PreparedStatement p = c.prepareStatement(sql)) {
            bind(p, args);
            try (ResultSet r = p.executeQuery()) {
                ResultSetMetaData md = r.getMetaData();
                while (r.next()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    for (int i = 1; i <= md.getColumnCount(); i++) {
                        Object v = r.getObject(i);
                        if (v instanceof Timestamp t) v = t.toInstant().toString();
                        else if (v instanceof java.sql.Date d) v = d.toString();
                        else if (v instanceof java.time.temporal.TemporalAccessor ta) v = ta.toString();
                        m.put(md.getColumnLabel(i), v);
                    }
                    out.add(m);
                }
            }
        }
        return out;
    }

    static Map<String, Object> one(Connection c, String sql, Object... args) throws SQLException {
        List<Map<String, Object>> r = rows(c, sql, args);
        return r.isEmpty() ? null : r.get(0);
    }

    static long num(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(sql)) {
            bind(p, args);
            try (ResultSet r = p.executeQuery()) { return r.next() ? r.getLong(1) : 0; }
        }
    }

    static double dbl(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(sql)) {
            bind(p, args);
            try (ResultSet r = p.executeQuery()) { return r.next() ? r.getDouble(1) : 0; }
        }
    }

    static int exec(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(sql)) { bind(p, args); return p.executeUpdate(); }
    }

    static long insert(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            bind(p, args);
            p.executeUpdate();
            try (ResultSet r = p.getGeneratedKeys()) { return r.next() ? r.getLong(1) : 0; }
        }
    }

    /** JSON numbers and strings both arrive as text from the browser; this keeps lookups short. */
    static String text(Object o) { return o == null ? "" : String.valueOf(o); }
}
