package com.fitnova;

import java.sql.*;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicLong;

/** Platform-wide helpers used by the AZITA console: editable settings, the audit trail and live server counters. */
final class Platform {
    private Platform() {}

    // ------------------------------------------------------------------ roles
    static final String SHOPPER = "SHOPPER", BRAND_ADMIN = "BRAND_ADMIN", AZITA_ADMIN = "AZITA_ADMIN", AZITA_TECH = "AZITA_TECH";
    static final List<String> ROLES = List.of(SHOPPER, BRAND_ADMIN, AZITA_ADMIN, AZITA_TECH);

    /** The page each role works in. */
    static String panelFor(String role) {
        return switch (role) {
            case BRAND_ADMIN -> "/brand.html";
            case AZITA_ADMIN, AZITA_TECH -> "/company.html";
            default -> "/";
        };
    }

    // --------------------------------------------------------------- settings
    /** key, label, type, default, min, max, help. Every one of these changes real behaviour somewhere in the server. */
    static final List<String[]> SETTINGS = List.of(
        new String[]{"registration_open", "Open shopper registration", "bool", "true", "", "", "When off, new shoppers cannot create accounts. Existing accounts keep working."},
        new String[]{"maintenance_mode", "Pause new orders", "bool", "false", "", "", "When on, shoppers can browse and get sizes but cannot place orders or create gift links."},
        new String[]{"min_password_length", "Minimum password length", "int", "8", "8", "32", "Applies to new shopper accounts and to password resets."},
        new String[]{"session_hours", "Sign-in session length (hours)", "int", "12", "1", "168", "After this time a person has to sign in again."},
        new String[]{"gift_link_hours", "Gift link lifetime (hours)", "int", "72", "1", "720", "How long a recipient has to share their size."},
        new String[]{"exchange_window_days", "Exchange window (days)", "int", "14", "1", "90", "Shoppers can request an exchange this many days after ordering."},
        new String[]{"fit_data_retention_days", "Keep fit history for (days)", "int", "365", "30", "3650", "Used by the privacy purge: older fit suggestions and feedback are deleted."},
        new String[]{"ml_alert_threshold_pct", "Alert when true-to-size falls below (%)", "int", "70", "30", "95", "The fit model monitor recommends retraining under this rate."}
    );

    static String get(Connection c, String key) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("SELECT svalue FROM platform_settings WHERE skey=?")) {
            p.setString(1, key);
            try (ResultSet r = p.executeQuery()) { if (r.next()) return r.getString(1); }
        }
        for (String[] s : SETTINGS) if (s[0].equals(key)) return s[3];
        return "";
    }
    static boolean bool(Connection c, String key) throws SQLException { return "true".equalsIgnoreCase(get(c, key)); }
    static int integer(Connection c, String key) throws SQLException {
        try { return Integer.parseInt(get(c, key).trim()); } catch (NumberFormatException e) { return Integer.parseInt(def(key)); }
    }
    private static String def(String key) { for (String[] s : SETTINGS) if (s[0].equals(key)) return s[3]; return "0"; }

    static void set(Connection c, String key, String value, long uid) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("INSERT INTO platform_settings(skey,svalue,updated_by) VALUES(?,?,?) ON DUPLICATE KEY UPDATE svalue=VALUES(svalue),updated_by=VALUES(updated_by)")) {
            p.setString(1, key); p.setString(2, value); p.setLong(3, uid); p.executeUpdate();
        }
    }

    // ------------------------------------------------------------------ audit
    static void audit(Connection c, long uid, String role, String action, String detail) {
        try (PreparedStatement p = c.prepareStatement("INSERT INTO audit_log(actor_id,actor_role,action,detail) VALUES(?,?,?,?)")) {
            p.setLong(1, uid); p.setString(2, role); p.setString(3, action); p.setString(4, detail == null ? "" : detail.length() > 480 ? detail.substring(0, 480) : detail);
            p.executeUpdate();
        } catch (SQLException ignored) { /* the audit trail must never break the action it records */ }
    }

    // ---------------------------------------------------------------- metrics
    static final long STARTED = System.currentTimeMillis();
    static final AtomicLong REQUESTS = new AtomicLong(), ERRORS = new AtomicLong();
    static final ConcurrentLinkedDeque<String[]> RECENT_ERRORS = new ConcurrentLinkedDeque<>();

    static void error(String path, String message) {
        ERRORS.incrementAndGet();
        RECENT_ERRORS.addFirst(new String[]{java.time.Instant.now().toString(), path, message == null ? "" : message});
        while (RECENT_ERRORS.size() > 25) RECENT_ERRORS.pollLast();
    }
}
