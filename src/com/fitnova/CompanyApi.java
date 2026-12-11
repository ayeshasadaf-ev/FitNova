package com.fitnova;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;
import java.sql.*;
import java.time.LocalDate;
import java.util.*;

import static com.fitnova.FitNovaServer.*;

/**
 * AZITA Admin console. Follows the "FitNova - Platform Management" use case diagram:
 * view platform analytics, manage user accounts, manage platform settings (extended by enforcing data privacy and security),
 * onboard and manage partner brands (extended by brand contracts and subscriptions).
 * Only AZITA_ADMIN accounts can call these endpoints; the AZITA tech team has its own endpoints in TechApi.
 */
final class CompanyApi {
    private CompanyApi() {}

    private static String tempPassword() { return "Fn-" + token().substring(0, 9); }

    // ---------------------------------------------------------------- analytics
    static void analytics(HttpExchange x) throws Exception {
        method(x, "GET");
        require(x, Platform.AZITA_ADMIN);
        Map<String, Object> d = new LinkedHashMap<>();
        try (Connection c = Database.connect()) {
            d.put("shoppers", Db.num(c, "SELECT COUNT(*) FROM users WHERE role='SHOPPER'"));
            d.put("newShoppers30", Db.num(c, "SELECT COUNT(*) FROM users WHERE role='SHOPPER' AND created_at >= NOW() - INTERVAL 30 DAY"));
            d.put("brandsActive", Db.num(c, "SELECT COUNT(*) FROM brands WHERE status='ACTIVE'"));
            d.put("brandsTotal", Db.num(c, "SELECT COUNT(*) FROM brands"));
            d.put("products", Db.num(c, "SELECT COUNT(*) FROM products WHERE active=1"));
            d.put("fitSuggestions", Db.num(c, "SELECT COUNT(*) FROM recommendations"));
            d.put("orders", Db.num(c, "SELECT COUNT(*) FROM orders"));
            d.put("revenue", Db.dbl(c, "SELECT COALESCE(SUM(total),0) FROM orders"));
            d.put("monthlyRecurring", Db.dbl(c, "SELECT COALESCE(SUM(monthly_fee),0) FROM brand_contracts WHERE status='ACTIVE' AND end_date >= CURDATE()"));
            Map<String, Object> avg = Db.one(c, "SELECT AVG(match_pct) a FROM recommendations WHERE match_pct IS NOT NULL");
            d.put("avgMatchPct", avg == null || avg.get("a") == null ? null : Sizing.round1(((Number) avg.get("a")).doubleValue()));
            Map<String, Long> fb = new LinkedHashMap<>();
            fb.put("TIGHT", 0L); fb.put("TRUE", 0L); fb.put("LOOSE", 0L);
            for (Map<String, Object> r : Db.rows(c, "SELECT fit_result k,COUNT(*) n FROM recommendation_feedback WHERE fit_result IS NOT NULL GROUP BY fit_result")) fb.put((String) r.get("k"), ((Number) r.get("n")).longValue());
            d.put("fitFeedback", fb);
            d.put("signups", Db.rows(c, "SELECT DATE(created_at) day,COUNT(*) n FROM users WHERE role='SHOPPER' AND created_at >= NOW() - INTERVAL 30 DAY GROUP BY DATE(created_at) ORDER BY day"));
            d.put("suggestionsTrend", Db.rows(c, "SELECT DATE(created_at) day,COUNT(*) n FROM recommendations WHERE created_at >= NOW() - INTERVAL 30 DAY GROUP BY DATE(created_at) ORDER BY day"));
            d.put("sizeDistribution", Db.rows(c, "SELECT size_label size,COUNT(*) count FROM recommendations GROUP BY size_label ORDER BY count DESC LIMIT 6"));
            d.put("ordersByStatus", Db.rows(c, "SELECT status,COUNT(*) n FROM orders GROUP BY status"));
            d.put("brands", Db.rows(c, "SELECT b.id,b.name,b.status," +
                "(SELECT COUNT(*) FROM products p WHERE p.brand_id=b.id AND p.active=1) products," +
                "(SELECT COUNT(*) FROM recommendations r JOIN products p ON p.id=r.product_id WHERE p.brand_id=b.id) suggestions," +
                "(SELECT COUNT(*) FROM orders o JOIN products p ON p.id=o.product_id WHERE p.brand_id=b.id) orders," +
                "(SELECT COALESCE(SUM(o.total),0) FROM orders o JOIN products p ON p.id=o.product_id WHERE p.brand_id=b.id) revenue," +
                "(SELECT COUNT(*) FROM recommendation_feedback f JOIN products p ON p.id=f.product_id WHERE p.brand_id=b.id AND f.fit_result IS NOT NULL) feedback," +
                "(SELECT SUM(f.fit_result='TRUE') FROM recommendation_feedback f JOIN products p ON p.id=f.product_id WHERE p.brand_id=b.id AND f.fit_result IS NOT NULL) trueCount," +
                "(SELECT plan FROM brand_contracts k WHERE k.brand_id=b.id AND k.status='ACTIVE' AND k.end_date >= CURDATE() ORDER BY k.end_date DESC LIMIT 1) plan " +
                "FROM brands b ORDER BY b.name"));
        }
        send(x, 200, d);
    }

    // -------------------------------------------------------------------- users
    static void users(HttpExchange x) throws Exception {
        method(x, "GET");
        require(x, Platform.AZITA_ADMIN);
        String q = param(x, "q").trim(), role = param(x, "role"), status = param(x, "status");
        try (Connection c = Database.connect()) {
            StringBuilder sql = new StringBuilder("SELECT u.id,u.full_name name,u.email,u.role,u.status,u.brand_id brandId,b.name brand,u.created_at createdAt,u.last_login lastLogin," +
                "(SELECT COUNT(*) FROM recommendations r WHERE r.user_id=u.id) suggestions,(SELECT COUNT(*) FROM orders o WHERE o.user_id=u.id) orders FROM users u LEFT JOIN brands b ON b.id=u.brand_id WHERE (u.full_name LIKE ? OR u.email LIKE ?)");
            List<Object> args = new ArrayList<>(List.of("%" + q + "%", "%" + q + "%"));
            if (Platform.ROLES.contains(role)) { sql.append(" AND u.role=?"); args.add(role); }
            if (List.of("ACTIVE", "SUSPENDED").contains(status)) { sql.append(" AND u.status=?"); args.add(status); }
            sql.append(" ORDER BY u.id DESC LIMIT 200");
            Map<String, Object> counts = new LinkedHashMap<>();
            for (String r : Platform.ROLES) counts.put(r, Db.num(c, "SELECT COUNT(*) FROM users WHERE role=?", r));
            send(x, 200, Map.of("users", Db.rows(c, sql.toString(), args.toArray()), "counts", counts, "brands", Db.rows(c, "SELECT id,name FROM brands ORDER BY name")));
        }
    }

    private static void keepOneAdmin(Connection c, long targetId) throws SQLException {
        Map<String, Object> t = Db.one(c, "SELECT role,status FROM users WHERE id=?", targetId);
        if (t != null && Platform.AZITA_ADMIN.equals(t.get("role")) && "ACTIVE".equals(t.get("status")) && Db.num(c, "SELECT COUNT(*) FROM users WHERE role='AZITA_ADMIN' AND status='ACTIVE' AND id<>?", targetId) == 0)
            throw new IllegalArgumentException("Keep at least one active AZITA admin account.");
    }

    static void userAction(HttpExchange x) throws Exception {
        method(x, "POST");
        FitNovaServer.Auth me = require(x, Platform.AZITA_ADMIN);
        JsonObject j = body(x);
        long id = lng(j, "id");
        String action = str(j, "action", "");
        if (id == me.id()) throw new IllegalArgumentException("You cannot change your own account here.");
        try (Connection c = Database.connect()) {
            Map<String, Object> u = Db.one(c, "SELECT email,role FROM users WHERE id=?", id);
            if (u == null) throw new ApiException(404, "That account was not found.");
            String email = (String) u.get("email");
            switch (action) {
                case "suspend" -> {
                    keepOneAdmin(c, id);
                    Db.exec(c, "UPDATE users SET status='SUSPENDED' WHERE id=?", id);
                    SESSIONS.values().removeIf(v -> v.userId() == id);
                    Platform.audit(c, me.id(), me.role(), "USER_SUSPENDED", email);
                    send(x, 200, Map.of("message", email + " is suspended and signed out."));
                }
                case "activate" -> { Db.exec(c, "UPDATE users SET status='ACTIVE' WHERE id=?", id); Platform.audit(c, me.id(), me.role(), "USER_ACTIVATED", email); send(x, 200, Map.of("message", email + " can sign in again.")); }
                case "role" -> {
                    String role = str(j, "role", ""); long brandId = lng(j, "brandId");
                    if (!Platform.ROLES.contains(role)) throw new IllegalArgumentException("Choose a role.");
                    if (role.equals(Platform.BRAND_ADMIN) && Db.num(c, "SELECT COUNT(*) FROM brands WHERE id=?", brandId) == 0) throw new IllegalArgumentException("Choose the brand this admin belongs to.");
                    if (!role.equals(Platform.AZITA_ADMIN)) keepOneAdmin(c, id);
                    Db.exec(c, "UPDATE users SET role=?,brand_id=? WHERE id=?", role, role.equals(Platform.BRAND_ADMIN) ? brandId : null, id);
                    SESSIONS.values().removeIf(v -> v.userId() == id);
                    Platform.audit(c, me.id(), me.role(), "ROLE_CHANGED", email + " -> " + role);
                    send(x, 200, Map.of("message", email + " is now " + role.toLowerCase().replace('_', ' ') + "."));
                }
                case "reset" -> {
                    String pw = tempPassword();
                    Db.exec(c, "UPDATE users SET password_hash=? WHERE id=?", PasswordUtil.hash(pw), id);
                    SESSIONS.values().removeIf(v -> v.userId() == id);
                    Platform.audit(c, me.id(), me.role(), "PASSWORD_RESET", email);
                    send(x, 200, Map.of("message", "Password reset for " + email + ". Share the temporary password privately.", "tempPassword", pw));
                }
                case "delete" -> {
                    keepOneAdmin(c, id);
                    Db.exec(c, "DELETE FROM users WHERE id=?", id);
                    SESSIONS.values().removeIf(v -> v.userId() == id);
                    Platform.audit(c, me.id(), me.role(), "USER_DELETED", email);
                    send(x, 200, Map.of("message", email + " and all their data were deleted."));
                }
                default -> throw new IllegalArgumentException("Unknown action.");
            }
        }
    }

    static void createStaff(HttpExchange x) throws Exception {
        method(x, "POST");
        FitNovaServer.Auth me = require(x, Platform.AZITA_ADMIN);
        JsonObject j = body(x);
        String name = str(j, "fullName", "").trim(), email = str(j, "email", "").trim().toLowerCase(), role = str(j, "role", "");
        long brandId = lng(j, "brandId");
        if (name.isEmpty() || !email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) throw new IllegalArgumentException("Enter a name and a valid email.");
        if (!List.of(Platform.BRAND_ADMIN, Platform.AZITA_ADMIN, Platform.AZITA_TECH).contains(role)) throw new IllegalArgumentException("Choose a staff role.");
        try (Connection c = Database.connect()) {
            if (role.equals(Platform.BRAND_ADMIN) && Db.num(c, "SELECT COUNT(*) FROM brands WHERE id=?", brandId) == 0) throw new IllegalArgumentException("Choose the brand this admin belongs to.");
            if (Db.num(c, "SELECT COUNT(*) FROM users WHERE email=?", email) > 0) throw new IllegalArgumentException("An account with this email already exists.");
            String pw = tempPassword();
            Db.insert(c, "INSERT INTO users(full_name,email,password_hash,role,brand_id) VALUES(?,?,?,?,?)", name, email, PasswordUtil.hash(pw), role, role.equals(Platform.BRAND_ADMIN) ? brandId : null);
            Platform.audit(c, me.id(), me.role(), "STAFF_CREATED", email + " as " + role);
            send(x, 201, Map.of("message", "Account created for " + email + ".", "tempPassword", pw));
        }
    }

    // ----------------------------------------------------------------- settings
    static void settings(HttpExchange x) throws Exception {
        FitNovaServer.Auth me = require(x, Platform.AZITA_ADMIN);
        try (Connection c = Database.connect()) {
            if (is(x, "POST")) {
                JsonObject posted = body(x);
                JsonObject vals = posted.has("values") && posted.get("values").isJsonObject() ? posted.getAsJsonObject("values") : new JsonObject();
                List<String> changed = new ArrayList<>();
                for (String[] s : Platform.SETTINGS) {
                    if (!vals.has(s[0])) continue;
                    JsonElement e = vals.get(s[0]);
                    String v = e.getAsString().trim();
                    if (s[2].equals("bool")) v = v.equalsIgnoreCase("true") ? "true" : "false";
                    else {
                        int n;
                        try { n = Integer.parseInt(v); } catch (NumberFormatException ex) { throw new IllegalArgumentException(s[1] + " must be a whole number."); }
                        if (n < Integer.parseInt(s[4]) || n > Integer.parseInt(s[5])) throw new IllegalArgumentException(s[1] + " must be between " + s[4] + " and " + s[5] + ".");
                        v = String.valueOf(n);
                    }
                    if (!v.equals(Platform.get(c, s[0]))) { Platform.set(c, s[0], v, me.id()); changed.add(s[0] + "=" + v); }
                }
                if (!changed.isEmpty()) Platform.audit(c, me.id(), me.role(), "SETTINGS_CHANGED", String.join(", ", changed));
                send(x, 200, Map.of("message", changed.isEmpty() ? "Nothing changed." : "Settings saved (" + changed.size() + " changed)."));
                return;
            }
            method(x, "GET");
            List<Map<String, Object>> out = new ArrayList<>();
            for (String[] s : Platform.SETTINGS) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("key", s[0]); m.put("label", s[1]); m.put("type", s[2]); m.put("value", Platform.get(c, s[0])); m.put("min", s[4]); m.put("max", s[5]); m.put("help", s[6]);
                out.add(m);
            }
            send(x, 200, out);
        }
    }

    // ------------------------------------------------- privacy and security
    /** "Enforce Data Privacy & Security": what is stored, how long, who did what, and the controls to enforce it. */
    static void privacy(HttpExchange x) throws Exception {
        method(x, "GET");
        require(x, Platform.AZITA_ADMIN);
        try (Connection c = Database.connect()) {
            int days = Platform.integer(c, "fit_data_retention_days");
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("retentionDays", days);
            d.put("photoConsentGiven", Db.num(c, "SELECT COUNT(*) FROM privacy_consents WHERE photo_consent=1"));
            d.put("shoppers", Db.num(c, "SELECT COUNT(*) FROM users WHERE role='SHOPPER'"));
            d.put("fitProfiles", Db.num(c, "SELECT COUNT(*) FROM fit_profiles"));
            d.put("fitSuggestions", Db.num(c, "SELECT COUNT(*) FROM recommendations"));
            d.put("feedbackRows", Db.num(c, "SELECT COUNT(*) FROM recommendation_feedback"));
            d.put("savedLooks", Db.num(c, "SELECT COUNT(*) FROM design_sessions"));
            d.put("staleSuggestions", Db.num(c, "SELECT COUNT(*) FROM recommendations WHERE created_at < NOW() - INTERVAL ? DAY", days));
            d.put("staleFeedback", Db.num(c, "SELECT COUNT(*) FROM recommendation_feedback WHERE created_at < NOW() - INTERVAL ? DAY", days));
            long now = System.currentTimeMillis();
            d.put("activeSessions", SESSIONS.values().stream().filter(s -> s.expires() > now).count());
            d.put("staffAccounts", Db.num(c, "SELECT COUNT(*) FROM users WHERE role<>'SHOPPER'"));
            d.put("suspended", Db.num(c, "SELECT COUNT(*) FROM users WHERE status='SUSPENDED'"));
            d.put("audit", Db.rows(c, "SELECT a.id,a.action,a.detail,a.actor_role role,a.created_at createdAt,u.full_name actor FROM audit_log a LEFT JOIN users u ON u.id=a.actor_id ORDER BY a.id DESC LIMIT 60"));
            send(x, 200, d);
        }
    }

    static void purge(HttpExchange x) throws Exception {
        method(x, "POST");
        FitNovaServer.Auth me = require(x, Platform.AZITA_ADMIN);
        if (!bool(body(x), "confirm")) throw new IllegalArgumentException("Confirm the purge first.");
        try (Connection c = Database.connect()) {
            int days = Platform.integer(c, "fit_data_retention_days");
            int fb = Db.exec(c, "DELETE FROM recommendation_feedback WHERE created_at < NOW() - INTERVAL ? DAY", days);
            int rec = Db.exec(c, "DELETE FROM recommendations WHERE created_at < NOW() - INTERVAL ? DAY", days);
            Platform.audit(c, me.id(), me.role(), "RETENTION_PURGE", rec + " fit suggestions and " + fb + " feedback rows older than " + days + " days");
            send(x, 200, Map.of("message", "Deleted " + rec + " fit suggestions and " + fb + " feedback entries older than " + days + " days."));
        }
    }

    static void signOutAll(HttpExchange x) throws Exception {
        method(x, "POST");
        FitNovaServer.Auth me = require(x, Platform.AZITA_ADMIN);
        String h = x.getRequestHeaders().getFirst("Authorization");
        String keep = h != null && h.startsWith("Bearer ") ? h.substring(7) : "";
        int before = SESSIONS.size();
        SESSIONS.keySet().removeIf(k -> !k.equals(keep));
        try (Connection c = Database.connect()) { Platform.audit(c, me.id(), me.role(), "SIGN_OUT_ALL", (before - SESSIONS.size()) + " sessions ended"); }
        send(x, 200, Map.of("message", (before - SESSIONS.size()) + " other sessions were signed out."));
    }

    // ------------------------------------------------------------------- brands
    static void brands(HttpExchange x) throws Exception {
        FitNovaServer.Auth me = require(x, Platform.AZITA_ADMIN);
        try (Connection c = Database.connect()) {
            if (is(x, "GET")) {
                send(x, 200, Db.rows(c, "SELECT b.id,b.name,b.description,b.status,b.contact_email contactEmail,b.website,b.created_at createdAt," +
                    "(SELECT COUNT(*) FROM products p WHERE p.brand_id=b.id) products,(SELECT COUNT(*) FROM booth_locations l WHERE l.brand_id=b.id) booths," +
                    "(SELECT GROUP_CONCAT(u.email SEPARATOR ', ') FROM users u WHERE u.brand_id=b.id AND u.role='BRAND_ADMIN') admins," +
                    "(SELECT plan FROM brand_contracts k WHERE k.brand_id=b.id AND k.status='ACTIVE' AND k.end_date >= CURDATE() ORDER BY k.end_date DESC LIMIT 1) plan," +
                    "(SELECT end_date FROM brand_contracts k WHERE k.brand_id=b.id AND k.status='ACTIVE' AND k.end_date >= CURDATE() ORDER BY k.end_date DESC LIMIT 1) contractEnd," +
                    "(SELECT status FROM brand_integrations i WHERE i.brand_id=b.id) integration FROM brands b ORDER BY b.name"));
                return;
            }
            method(x, "POST");
            JsonObject j = body(x);
            String name = str(j, "name", "").trim(), desc = str(j, "description", "").trim(), email = str(j, "contactEmail", "").trim(), site = str(j, "website", "").trim();
            String adminName = str(j, "adminName", "").trim(), adminEmail = str(j, "adminEmail", "").trim().toLowerCase();
            if (name.length() < 2) throw new IllegalArgumentException("Enter the brand name.");
            if (Db.num(c, "SELECT COUNT(*) FROM brands WHERE LOWER(name)=LOWER(?)", name) > 0) throw new IllegalArgumentException("A brand called " + name + " already exists.");
            if (!email.isEmpty() && !email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) throw new IllegalArgumentException("Enter a valid contact email.");
            if (!site.isEmpty() && !site.matches("^https?://.+")) throw new IllegalArgumentException("The website must start with http:// or https://");
            if (adminName.isEmpty() || !adminEmail.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) throw new IllegalArgumentException("Enter the brand admin's name and email.");
            if (Db.num(c, "SELECT COUNT(*) FROM users WHERE email=?", adminEmail) > 0) throw new IllegalArgumentException("An account with " + adminEmail + " already exists.");
            String pw = tempPassword();
            c.setAutoCommit(false);
            try {
                long id = Db.insert(c, "INSERT INTO brands(name,description,status,contact_email,website) VALUES(?,?,'ONBOARDING',?,?)", name, desc.isEmpty() ? null : desc, email.isEmpty() ? null : email, site.isEmpty() ? null : site);
                Db.insert(c, "INSERT INTO users(full_name,email,password_hash,role,brand_id) VALUES(?,?,?,'BRAND_ADMIN',?)", adminName, adminEmail, PasswordUtil.hash(pw), id);
                Db.exec(c, "INSERT INTO brand_integrations(brand_id,platform,site_url,api_key) VALUES(?,?,?,?)", id, "Website", site.isEmpty() ? null : site, Schema.newApiKey());
                c.commit(); c.setAutoCommit(true);
                Platform.audit(c, me.id(), me.role(), "BRAND_ONBOARDED", name + " (admin " + adminEmail + ")");
                send(x, 201, Map.of("id", id, "message", name + " is onboarding. Add a contract, then activate the brand.", "adminEmail", adminEmail, "tempPassword", pw));
            } catch (Exception e) { c.rollback(); throw e; }
        }
    }

    static void updateBrand(HttpExchange x) throws Exception {
        method(x, "POST");
        FitNovaServer.Auth me = require(x, Platform.AZITA_ADMIN);
        JsonObject j = body(x);
        long id = lng(j, "id");
        try (Connection c = Database.connect()) {
            Map<String, Object> b = Db.one(c, "SELECT name,status FROM brands WHERE id=?", id);
            if (b == null) throw new ApiException(404, "That brand was not found.");
            String status = str(j, "status", (String) b.get("status"));
            if (!List.of("ONBOARDING", "ACTIVE", "SUSPENDED").contains(status)) throw new IllegalArgumentException("Choose a status.");
            if (status.equals("ACTIVE") && BrandApi.activeContract(c, id) == null) throw new IllegalArgumentException("Add an active contract before activating " + b.get("name") + ".");
            String email = str(j, "contactEmail", "").trim(), site = str(j, "website", "").trim();
            if (!email.isEmpty() && !email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) throw new IllegalArgumentException("Enter a valid contact email.");
            if (!site.isEmpty() && !site.matches("^https?://.+")) throw new IllegalArgumentException("The website must start with http:// or https://");
            Db.exec(c, "UPDATE brands SET status=?,description=COALESCE(?,description),contact_email=?,website=? WHERE id=?", status, j.has("description") ? str(j, "description", "").trim() : null, email.isEmpty() ? null : email, site.isEmpty() ? null : site, id);
            if (!status.equals(b.get("status"))) Platform.audit(c, me.id(), me.role(), "BRAND_STATUS", b.get("name") + ": " + b.get("status") + " -> " + status);
            send(x, 200, Map.of("message", b.get("name") + " saved."));
        }
    }

    // ---------------------------------------------------------------- contracts
    static final List<String[]> PLANS = List.of(new String[]{"Pilot", "15000", "1"}, new String[]{"Standard", "45000", "3"}, new String[]{"Premium", "90000", "10"});

    static void contracts(HttpExchange x) throws Exception {
        FitNovaServer.Auth me = require(x, Platform.AZITA_ADMIN);
        try (Connection c = Database.connect()) {
            if (is(x, "GET")) {
                List<Map<String, Object>> plans = new ArrayList<>();
                for (String[] p : PLANS) plans.add(Map.of("plan", p[0], "fee", Integer.parseInt(p[1]), "booths", Integer.parseInt(p[2])));
                send(x, 200, Map.of("plans", plans, "contracts", Db.rows(c, "SELECT k.id,k.brand_id brandId,b.name brand,k.plan,k.monthly_fee fee,k.booth_limit boothLimit,k.start_date startDate,k.end_date endDate," +
                    "CASE WHEN k.status='ACTIVE' AND k.end_date < CURDATE() THEN 'EXPIRED' ELSE k.status END status,DATEDIFF(k.end_date,CURDATE()) daysLeft,k.notes " +
                    "FROM brand_contracts k JOIN brands b ON b.id=k.brand_id ORDER BY b.name,k.end_date DESC")));
                return;
            }
            method(x, "POST");
            JsonObject j = body(x);
            long brandId = lng(j, "brandId");
            String plan = str(j, "plan", ""), notes = str(j, "notes", "").trim();
            if (PLANS.stream().noneMatch(p -> p[0].equals(plan))) throw new IllegalArgumentException("Choose a plan.");
            double fee = num(j, "monthlyFee"); int booths = (int) num(j, "boothLimit");
            if (fee < 0 || fee > 10_000_000) throw new IllegalArgumentException("Enter a monthly fee.");
            if (booths < 0 || booths > 50) throw new IllegalArgumentException("Booth limit must be between 0 and 50.");
            LocalDate start, end;
            try { start = LocalDate.parse(str(j, "startDate", "")); end = LocalDate.parse(str(j, "endDate", "")); } catch (Exception e) { throw new IllegalArgumentException("Enter the start and end dates."); }
            if (!end.isAfter(start)) throw new IllegalArgumentException("The end date must be after the start date.");
            Map<String, Object> brandRow = Db.one(c, "SELECT name FROM brands WHERE id=?", brandId);
            if (brandRow == null) throw new IllegalArgumentException("Choose a brand.");
            String name = (String) brandRow.get("name");
            c.setAutoCommit(false);
            try {
                int replaced = Db.exec(c, "UPDATE brand_contracts SET status='EXPIRED' WHERE brand_id=? AND status='ACTIVE'", brandId);
                Db.insert(c, "INSERT INTO brand_contracts(brand_id,plan,monthly_fee,booth_limit,start_date,end_date,notes) VALUES(?,?,?,?,?,?,?)", brandId, plan, fee, booths, start.toString(), end.toString(), notes.isEmpty() ? null : notes);
                c.commit(); c.setAutoCommit(true);
                Platform.audit(c, me.id(), me.role(), "CONTRACT_ADDED", name + ": " + plan + " until " + end);
                send(x, 201, Map.of("message", plan + " contract added for " + name + (replaced > 0 ? ". The previous contract was closed." : ".")));
            } catch (Exception e) { c.rollback(); throw e; }
        }
    }

    static void updateContract(HttpExchange x) throws Exception {
        method(x, "POST");
        FitNovaServer.Auth me = require(x, Platform.AZITA_ADMIN);
        JsonObject j = body(x);
        long id = lng(j, "id");
        String status = str(j, "status", "");
        if (!List.of("ACTIVE", "CANCELLED", "EXPIRED").contains(status)) throw new IllegalArgumentException("Choose a status.");
        try (Connection c = Database.connect()) {
            Map<String, Object> k = Db.one(c, "SELECT k.brand_id,k.plan,b.name FROM brand_contracts k JOIN brands b ON b.id=k.brand_id WHERE k.id=?", id);
            if (k == null) throw new ApiException(404, "That contract was not found.");
            String end = str(j, "endDate", "");
            if (!end.isEmpty()) {
                try { LocalDate.parse(end); } catch (Exception e) { throw new IllegalArgumentException("Enter a valid end date."); }
            }
            c.setAutoCommit(false);
            try {
                if (status.equals("ACTIVE")) Db.exec(c, "UPDATE brand_contracts SET status='EXPIRED' WHERE brand_id=? AND status='ACTIVE' AND id<>?", k.get("brand_id"), id);
                Db.exec(c, "UPDATE brand_contracts SET status=?,end_date=COALESCE(NULLIF(?,''),end_date) WHERE id=?", status, end, id);
                c.commit(); c.setAutoCommit(true);
            } catch (Exception e) { c.rollback(); throw e; }
            Platform.audit(c, me.id(), me.role(), "CONTRACT_" + status, k.get("name") + ": " + k.get("plan"));
            send(x, 200, Map.of("message", k.get("name") + " contract is now " + status.toLowerCase() + "."));
        }
    }
}
