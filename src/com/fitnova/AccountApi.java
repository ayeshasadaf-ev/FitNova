package com.fitnova;

import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;
import java.sql.*;
import java.util.*;

import static com.fitnova.FitNovaServer.*;

/** Saved profile, recommendation history, photo consent and "delete my data". */
final class AccountApi {
    private AccountApi() {}

    static void profile(HttpExchange x) throws Exception {
        long uid = userId(x);
        if (is(x, "GET")) {
            try (Connection c = Database.connect(); PreparedStatement p = c.prepareStatement(
                    "SELECT bust_cm,waist_cm,hips_cm,height_cm,fit_preference,audience,build FROM fit_profiles WHERE user_id=?")) {
                p.setLong(1, uid);
                try (ResultSet r = p.executeQuery()) {
                    if (!r.next()) { send(x, 200, Map.of()); return; }
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("bustCm", r.getObject(1)); m.put("waistCm", r.getObject(2)); m.put("hipsCm", r.getObject(3));
                    m.put("heightCm", r.getObject(4)); m.put("fitPreference", r.getString(5)); m.put("audience", r.getString(6)); m.put("build", r.getString(7));
                    send(x, 200, m);
                }
            }
        } else {
            method(x, "POST");
            JsonObject j = body(x);
            for (String k : new String[]{"bustCm", "waistCm", "hipsCm", "heightCm"}) {
                double v = num(j, k);
                if (v != 0 && (v < 40 || v > 230)) throw new IllegalArgumentException("Check your measurements: values must be in centimetres.");
            }
            try (Connection c = Database.connect(); PreparedStatement p = c.prepareStatement(
                    "INSERT INTO fit_profiles(user_id,bust_cm,waist_cm,hips_cm,height_cm,fit_preference,audience,build) VALUES(?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE bust_cm=VALUES(bust_cm),waist_cm=VALUES(waist_cm),hips_cm=VALUES(hips_cm),height_cm=VALUES(height_cm),fit_preference=VALUES(fit_preference),audience=VALUES(audience),build=VALUES(build)")) {
                p.setLong(1, uid); p.setDouble(2, num(j, "bustCm")); p.setDouble(3, num(j, "waistCm")); p.setDouble(4, num(j, "hipsCm")); p.setDouble(5, num(j, "heightCm"));
                p.setString(6, str(j, "fitPreference", "REGULAR")); p.setString(7, str(j, "audience", "Women")); p.setString(8, str(j, "build", "average"));
                p.executeUpdate();
                send(x, 200, Map.of("message", "Fit profile saved"));
            }
        }
    }

    /** Used by /fit/recommend when the shopper ticks "save to my profile". Keeps audience/build untouched. */
    static void saveMeasurements(Connection c, long uid, double bust, double waist, double hips, double height, String pref) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "INSERT INTO fit_profiles(user_id,bust_cm,waist_cm,hips_cm,height_cm,fit_preference) VALUES(?,?,?,?,?,?) ON DUPLICATE KEY UPDATE bust_cm=VALUES(bust_cm),waist_cm=VALUES(waist_cm),hips_cm=VALUES(hips_cm),height_cm=IF(VALUES(height_cm)>0,VALUES(height_cm),height_cm),fit_preference=VALUES(fit_preference)")) {
            p.setLong(1, uid); p.setDouble(2, bust); p.setDouble(3, waist); p.setDouble(4, hips); p.setDouble(5, height); p.setString(6, pref);
            p.executeUpdate();
        }
    }

    static void history(HttpExchange x) throws Exception {
        method(x, "GET");
        long uid = userId(x);
        List<Map<String, Object>> out = new ArrayList<>();
        try (Connection c = Database.connect(); PreparedStatement p = c.prepareStatement(
                "SELECT r.id,r.product_id,p.name product,p.image_url,b.name brand,r.size_label,r.alt_size,r.match_pct,r.chart_version,r.created_at," +
                "(SELECT f.fit_result FROM recommendation_feedback f WHERE f.recommendation_id=r.id ORDER BY f.id DESC LIMIT 1) fit_result " +
                "FROM recommendations r JOIN products p ON p.id=r.product_id JOIN brands b ON b.id=p.brand_id WHERE r.user_id=? ORDER BY r.id DESC LIMIT 60")) {
            p.setLong(1, uid);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", r.getLong("id")); m.put("productId", r.getLong("product_id")); m.put("product", r.getString("product"));
                    m.put("imageUrl", r.getString("image_url")); m.put("brand", r.getString("brand")); m.put("size", r.getString("size_label"));
                    m.put("altSize", r.getString("alt_size")); m.put("matchPct", r.getObject("match_pct")); m.put("chartVersion", r.getInt("chart_version"));
                    m.put("fitResult", r.getString("fit_result")); m.put("createdAt", ts(r, "created_at"));
                    out.add(m);
                }
            }
        }
        send(x, 200, out);
    }

    // ------------------------------------------------------------------ privacy
    static void privacy(HttpExchange x) throws Exception {
        method(x, "GET");
        long uid = userId(x);
        Map<String, Object> m = new LinkedHashMap<>();
        try (Connection c = Database.connect()) {
            m.put("photoConsent", false); m.put("consentedAt", null);
            try (PreparedStatement p = c.prepareStatement("SELECT photo_consent,consented_at FROM privacy_consents WHERE user_id=?")) {
                p.setLong(1, uid);
                try (ResultSet r = p.executeQuery()) { if (r.next()) { m.put("photoConsent", r.getBoolean(1)); m.put("consentedAt", ts(r, "consented_at")); } }
            }
            m.put("hasProfile", count(c, "SELECT COUNT(*) FROM fit_profiles WHERE user_id=?", uid) > 0);
            m.put("recommendations", count(c, "SELECT COUNT(*) FROM recommendations WHERE user_id=?", uid));
            m.put("designs", count(c, "SELECT COUNT(*) FROM design_sessions WHERE user_id=?", uid));
            m.put("saved", count(c, "SELECT COUNT(*) FROM saved_products WHERE user_id=?", uid));
        }
        send(x, 200, m);
    }

    static void consent(HttpExchange x) throws Exception {
        method(x, "POST");
        long uid = userId(x);
        boolean on = bool(body(x), "photoConsent");
        try (Connection c = Database.connect(); PreparedStatement p = c.prepareStatement(
                "INSERT INTO privacy_consents(user_id,photo_consent,consented_at) VALUES(?,?,?) ON DUPLICATE KEY UPDATE photo_consent=VALUES(photo_consent),consented_at=VALUES(consented_at)")) {
            p.setLong(1, uid); p.setBoolean(2, on);
            if (on) p.setTimestamp(3, new Timestamp(System.currentTimeMillis())); else p.setNull(3, Types.TIMESTAMP);
            p.executeUpdate();
            send(x, 200, Map.of("photoConsent", on, "message", on ? "Photo consent saved." : "Photo consent withdrawn."));
        }
    }

    /** scope "fit": erase profile, history, feedback, looks and saved pieces. scope "account": erase everything incl. the account. */
    static void deleteData(HttpExchange x) throws Exception {
        method(x, "POST");
        long uid = userId(x);
        JsonObject j = body(x);
        if (!bool(j, "confirm")) throw new IllegalArgumentException("Please confirm that you want to delete your data.");
        String scope = str(j, "scope", "fit");
        try (Connection c = Database.connect()) {
            if (scope.equals("account")) {
                try (PreparedStatement p = c.prepareStatement("SELECT role FROM users WHERE id=?")) {
                    p.setLong(1, uid);
                    try (ResultSet r = p.executeQuery()) { if (r.next() && !Platform.SHOPPER.equals(r.getString(1))) throw new ApiException(400, "Staff accounts are removed by AZITA admins, not from the shopper panel."); }
                }
                exec(c, "DELETE FROM users WHERE id=?", uid);
                SESSIONS.values().removeIf(v -> v.userId() == uid);
                send(x, 200, Map.of("message", "Your account and all its data were deleted.", "accountDeleted", true));
            } else {
                for (String t : new String[]{"fit_profiles", "recommendations", "recommendation_feedback", "design_sessions", "saved_products"})
                    exec(c, "DELETE FROM " + t + " WHERE user_id=?", uid);
                try (PreparedStatement p = c.prepareStatement("UPDATE privacy_consents SET photo_consent=0,consented_at=NULL WHERE user_id=?")) { p.setLong(1, uid); p.executeUpdate(); }
                send(x, 200, Map.of("message", "Your fit profile, history, looks and saved pieces were deleted.", "accountDeleted", false));
            }
        }
    }

    private static long count(Connection c, String sql, long uid) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(sql)) { p.setLong(1, uid); try (ResultSet r = p.executeQuery()) { r.next(); return r.getLong(1); } }
    }
    private static void exec(Connection c, String sql, long uid) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(sql)) { p.setLong(1, uid); p.executeUpdate(); }
    }
}
