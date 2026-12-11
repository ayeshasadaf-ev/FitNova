package com.fitnova;

import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;
import java.io.File;
import java.lang.management.ManagementFactory;
import java.net.HttpURLConnection;
import java.net.URI;
import java.sql.*;
import java.util.*;

import static com.fitnova.FitNovaServer.*;

/**
 * AZITA Tech Team console. Follows the "FitNova - Platform Management" use case diagram:
 * handle booth technical support, maintain brand API integration, monitor ML model performance
 * (extended by retraining the model), and manage infrastructure and servers.
 * Also hosts the public /api/v1 endpoints that a partner brand's website or app calls with its API key.
 */
final class TechApi {
    private TechApi() {}

    // ------------------------------------------------------------ booth support
    static void tickets(HttpExchange x) throws Exception {
        method(x, "GET");
        require(x, Platform.AZITA_TECH);
        String status = param(x, "status").toUpperCase();
        try (Connection c = Database.connect()) {
            StringBuilder sql = new StringBuilder("SELECT t.id,t.subject,t.description,t.priority,t.status,t.resolution,t.created_at createdAt,t.updated_at updatedAt,b.name brand,l.name booth,l.booth_code boothCode,u.full_name raisedBy FROM support_tickets t JOIN brands b ON b.id=t.brand_id LEFT JOIN booth_locations l ON l.id=t.booth_id LEFT JOIN users u ON u.id=t.raised_by WHERE 1=1");
            List<Object> args = new ArrayList<>();
            if (List.of("OPEN", "IN_PROGRESS", "RESOLVED").contains(status)) { sql.append(" AND t.status=?"); args.add(status); }
            sql.append(" ORDER BY FIELD(t.status,'OPEN','IN_PROGRESS','RESOLVED'),FIELD(t.priority,'HIGH','NORMAL','LOW'),t.id DESC LIMIT 200");
            Map<String, Object> counts = new LinkedHashMap<>();
            for (String s : List.of("OPEN", "IN_PROGRESS", "RESOLVED")) counts.put(s, Db.num(c, "SELECT COUNT(*) FROM support_tickets WHERE status=?", s));
            send(x, 200, Map.of("items", Db.rows(c, sql.toString(), args.toArray()), "counts", counts));
        }
    }

    static void updateTicket(HttpExchange x) throws Exception {
        method(x, "POST");
        FitNovaServer.Auth me = require(x, Platform.AZITA_TECH);
        JsonObject j = body(x);
        long id = lng(j, "id");
        String status = str(j, "status", ""), note = str(j, "resolution", "").trim();
        if (!List.of("OPEN", "IN_PROGRESS", "RESOLVED").contains(status)) throw new IllegalArgumentException("Choose a status.");
        if (status.equals("RESOLVED") && note.length() < 3) throw new IllegalArgumentException("Write what was done, so the brand can see it.");
        try (Connection c = Database.connect()) {
            if (Db.num(c, "SELECT COUNT(*) FROM support_tickets WHERE id=?", id) == 0) throw new ApiException(404, "That ticket was not found.");
            Db.exec(c, "UPDATE support_tickets SET status=?,resolution=COALESCE(NULLIF(?,''),resolution),handled_by=? WHERE id=?", status, note.length() > 500 ? note.substring(0, 500) : note, me.id(), id);
            Platform.audit(c, me.id(), me.role(), "TICKET_" + status, "#" + id);
        }
        send(x, 200, Map.of("message", "Ticket #" + id + " is now " + status.toLowerCase().replace('_', ' ') + "."));
    }

    static void booths(HttpExchange x) throws Exception {
        method(x, "GET");
        require(x, Platform.AZITA_TECH);
        try (Connection c = Database.connect()) {
            send(x, 200, Db.rows(c, "SELECT l.id,l.name,l.city,l.booth_code code,l.status,b.name brand,(SELECT COUNT(*) FROM support_tickets t WHERE t.booth_id=l.id AND t.status<>'RESOLVED') openTickets FROM booth_locations l JOIN brands b ON b.id=l.brand_id ORDER BY b.name,l.city"));
        }
    }

    static void boothStatus(HttpExchange x) throws Exception {
        method(x, "POST");
        FitNovaServer.Auth me = require(x, Platform.AZITA_TECH);
        JsonObject j = body(x);
        String st = str(j, "status", "");
        if (!List.of("ACTIVE", "INACTIVE", "MAINTENANCE").contains(st)) throw new IllegalArgumentException("Choose a booth status.");
        try (Connection c = Database.connect()) {
            if (Db.exec(c, "UPDATE booth_locations SET status=? WHERE id=?", st, lng(j, "id")) == 0) throw new ApiException(404, "That booth was not found.");
            Platform.audit(c, me.id(), me.role(), "BOOTH_STATUS", "booth " + lng(j, "id") + " -> " + st);
        }
        send(x, 200, Map.of("message", "Booth set to " + st.toLowerCase() + "."));
    }

    // ------------------------------------------------- brand API integration
    private static final List<String> PLATFORMS = List.of("Website", "Shopify", "WooCommerce", "Mobile app", "Custom");

    static void integrations(HttpExchange x) throws Exception {
        method(x, "GET");
        require(x, Platform.AZITA_TECH);
        try (Connection c = Database.connect()) {
            send(x, 200, Db.rows(c, "SELECT b.id brandId,b.name brand,b.status brandStatus,i.platform,i.site_url siteUrl,i.api_key apiKey,i.status,i.calls,i.last_call lastCall,i.last_check lastCheck,i.check_note checkNote FROM brands b LEFT JOIN brand_integrations i ON i.brand_id=b.id ORDER BY b.name"));
        }
    }

    private static void ensureRow(Connection c, long brandId) throws SQLException {
        if (Db.num(c, "SELECT COUNT(*) FROM brands WHERE id=?", brandId) == 0) throw new ApiException(404, "That brand was not found.");
        Db.exec(c, "INSERT IGNORE INTO brand_integrations(brand_id,api_key) VALUES(?,?)", brandId, Schema.newApiKey());
    }

    static void saveIntegration(HttpExchange x) throws Exception {
        method(x, "POST");
        FitNovaServer.Auth me = require(x, Platform.AZITA_TECH);
        JsonObject j = body(x);
        long brandId = lng(j, "brandId");
        String platform = str(j, "platform", "Website"), url = str(j, "siteUrl", "").trim();
        if (!PLATFORMS.contains(platform)) throw new IllegalArgumentException("Choose where FitNova is installed.");
        if (!url.isEmpty() && !url.matches("^https?://[^\\s]+$")) throw new IllegalArgumentException("The address must start with http:// or https://");
        try (Connection c = Database.connect()) {
            ensureRow(c, brandId);
            Db.exec(c, "UPDATE brand_integrations SET platform=?,site_url=? WHERE brand_id=?", platform, url.isEmpty() ? null : url, brandId);
            Platform.audit(c, me.id(), me.role(), "INTEGRATION_SAVED", "brand " + brandId + ": " + platform + " " + url);
        }
        send(x, 200, Map.of("message", "Integration details saved."));
    }

    static void rotateKey(HttpExchange x) throws Exception {
        method(x, "POST");
        FitNovaServer.Auth me = require(x, Platform.AZITA_TECH);
        long brandId = lng(body(x), "brandId");
        try (Connection c = Database.connect()) {
            ensureRow(c, brandId);
            Db.exec(c, "UPDATE brand_integrations SET api_key=?,status='NOT_CONNECTED',check_note='New key issued. Waiting for the first API call.' WHERE brand_id=?", Schema.newApiKey(), brandId);
            Platform.audit(c, me.id(), me.role(), "API_KEY_ROTATED", "brand " + brandId);
        }
        send(x, 200, Map.of("message", "New API key issued. The old key stops working now; give the new key to the brand's developers."));
    }

    /** Checks that the brand's site answers. The integration counts as connected once the site is reachable; calls show real usage of the key. */
    static void testIntegration(HttpExchange x) throws Exception {
        method(x, "POST");
        FitNovaServer.Auth me = require(x, Platform.AZITA_TECH);
        long brandId = lng(body(x), "brandId");
        try (Connection c = Database.connect()) {
            ensureRow(c, brandId);
            Map<String, Object> row = Db.one(c, "SELECT site_url,calls FROM brand_integrations WHERE brand_id=?", brandId);
            String url = Db.text(row.get("site_url"));
            if (url.isEmpty()) throw new IllegalArgumentException("Save the brand's website or app address first.");
            String status, note;
            try {
                HttpURLConnection h = (HttpURLConnection) URI.create(url).toURL().openConnection();
                h.setConnectTimeout(5000); h.setReadTimeout(5000); h.setRequestMethod("GET"); h.setInstanceFollowRedirects(true);
                int code = h.getResponseCode();
                h.disconnect();
                if (code < 500) { status = "CONNECTED"; note = "Site reachable (HTTP " + code + "). The API key has been used " + row.get("calls") + " times."; }
                else { status = "ERROR"; note = "The site answered with HTTP " + code + "."; }
            } catch (Exception e) { status = "ERROR"; note = "Could not reach the site: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()); }
            if (note.length() > 190) note = note.substring(0, 190);
            Db.exec(c, "UPDATE brand_integrations SET status=?,last_check=NOW(),check_note=? WHERE brand_id=?", status, note, brandId);
            Platform.audit(c, me.id(), me.role(), "INTEGRATION_TESTED", "brand " + brandId + ": " + status);
            send(x, 200, Map.of("status", status, "message", note));
        }
    }

    // -------------------------------------------------- public brand API (v1)
    private static long brandForKey(HttpExchange x, Connection c) throws SQLException {
        String key = x.getRequestHeaders().getFirst("X-Api-Key");
        if (key == null || key.isBlank()) key = param(x, "key");
        if (key == null || key.isBlank()) throw new ApiException(401, "Send your API key in the X-Api-Key header.");
        Map<String, Object> r = Db.one(c, "SELECT i.brand_id,b.status FROM brand_integrations i JOIN brands b ON b.id=i.brand_id WHERE i.api_key=?", key.trim());
        if (r == null) throw new ApiException(401, "That API key is not valid.");
        if (!"ACTIVE".equals(r.get("status"))) throw new ApiException(403, "This brand is not active on FitNova.");
        return ((Number) r.get("brand_id")).longValue();
    }

    static void v1Ping(HttpExchange x) throws Exception {
        method(x, "GET");
        try (Connection c = Database.connect()) {
            long b = brandForKey(x, c);
            Db.exec(c, "UPDATE brand_integrations SET calls=calls+1,last_call=NOW(),status='CONNECTED',check_note='API key verified by a live call.' WHERE brand_id=?", b);
            send(x, 200, Map.of("ok", true, "brand", Db.one(c, "SELECT name FROM brands WHERE id=?", b).get("name"), "service", "FitNova size API v1"));
        }
    }

    /** The call a brand's product page makes: measurements in, size for that product out. */
    static void v1Recommend(HttpExchange x) throws Exception {
        JsonObject j = is(x, "POST") ? body(x) : new JsonObject();
        if (!is(x, "POST") && !is(x, "GET")) throw new ApiException(405, "Use GET or POST for this request.");
        long pid = is(x, "POST") ? lng(j, "productId") : longParam(x, "productId");
        double bust = is(x, "POST") ? num(j, "bustCm") : parse(param(x, "bustCm")), waist = is(x, "POST") ? num(j, "waistCm") : parse(param(x, "waistCm")), hips = is(x, "POST") ? num(j, "hipsCm") : parse(param(x, "hipsCm"));
        boolean loose = is(x, "POST") ? str(j, "fitPreference", "REGULAR").equalsIgnoreCase("LOOSE") : param(x, "fitPreference").equalsIgnoreCase("LOOSE");
        if (pid <= 0 || bust < 40 || waist < 40 || hips < 40 || bust > 200 || waist > 200 || hips > 200) throw new IllegalArgumentException("Send productId, bustCm, waistCm and hipsCm (centimetres).");
        try (Connection c = Database.connect()) {
            long b = brandForKey(x, c);
            Map<String, Object> p = Db.one(c, "SELECT name,chart_version FROM products WHERE id=? AND brand_id=? AND active=1", pid, b);
            if (p == null) throw new ApiException(404, "That product is not one of your active products.");
            List<Sizing.Row> chart = Sizing.chart(c, pid);
            if (chart.isEmpty()) throw new IllegalArgumentException("This product has no size chart yet.");
            Map<String, Object> rec = Sizing.recommend(chart, bust, waist, hips, loose);
            Db.exec(c, "UPDATE brand_integrations SET calls=calls+1,last_call=NOW(),status='CONNECTED',check_note='API key verified by a live call.' WHERE brand_id=?", b);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("productId", pid); out.put("product", p.get("name")); out.put("size", rec.get("size")); out.put("altSize", rec.get("altSize")); out.put("range", rec.get("range"));
            out.put("matchPct", rec.get("matchPct")); out.put("chartVersion", p.get("chart_version"));
            send(x, 200, out);
        }
    }
    private static double parse(String s) { try { return Double.parseDouble(s); } catch (Exception e) { return 0; } }

    // ------------------------------------------- fit model: monitor and retrain
    static void loadCalibration(Connection c) throws SQLException {
        Map<String, Object> m = Db.one(c, "SELECT adjust_cm FROM ml_models WHERE status='ACTIVE' ORDER BY version DESC LIMIT 1");
        Sizing.calibrationCm = m == null ? 0 : ((Number) m.get("adjust_cm")).doubleValue();
    }

    private static Timestamp sinceActive(Connection c) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("SELECT version,created_at FROM ml_models WHERE status='ACTIVE' ORDER BY version DESC LIMIT 1"); ResultSet r = p.executeQuery()) {
            if (r.next() && r.getInt(1) > 1) return r.getTimestamp(2);
        }
        return Timestamp.valueOf("2000-01-01 00:00:00");
    }

    private static long[] feedbackCounts(Connection c, Timestamp since) throws SQLException {
        long[] n = new long[3];   // tight, true, loose
        for (Map<String, Object> r : Db.rows(c, "SELECT fit_result k,COUNT(*) n FROM recommendation_feedback WHERE fit_result IS NOT NULL AND created_at > ? GROUP BY fit_result", since)) {
            String k = (String) r.get("k"); long v = ((Number) r.get("n")).longValue();
            if (k.equals("TIGHT")) n[0] = v; else if (k.equals("TRUE")) n[1] = v; else if (k.equals("LOOSE")) n[2] = v;
        }
        return n;
    }

    private static Map<String, Object> monitor(Connection c) throws SQLException {
        Map<String, Object> d = new LinkedHashMap<>();
        long[] all = feedbackCounts(c, Timestamp.valueOf("2000-01-01 00:00:00"));
        Timestamp d30 = new Timestamp(System.currentTimeMillis() - 30L * 86_400_000L);
        long[] recent = feedbackCounts(c, d30);
        long allN = all[0] + all[1] + all[2], recentN = recent[0] + recent[1] + recent[2];
        int threshold = Platform.integer(c, "ml_alert_threshold_pct");
        Double recentRate = recentN > 0 ? Sizing.round1(recent[1] * 100.0 / recentN) : null;
        d.put("feedbackTotal", allN);
        d.put("allTime", Map.of("tight", all[0], "trueToSize", all[1], "loose", all[2]));
        d.put("last30", Map.of("tight", recent[0], "trueToSize", recent[1], "loose", recent[2], "total", recentN));
        d.put("trueRate30", recentRate);
        d.put("trueRateAll", allN > 0 ? Sizing.round1(all[1] * 100.0 / allN) : null);
        d.put("thresholdPct", threshold);
        d.put("alert", recentRate != null && recentN >= 5 && recentRate < threshold);
        long[] sinceModel = feedbackCounts(c, sinceActive(c));
        long newN = sinceModel[0] + sinceModel[1] + sinceModel[2];
        d.put("newSinceModel", newN);
        d.put("readyToRetrain", newN >= 5);
        d.put("calibrationCm", Sizing.calibrationCm);
        Map<String, Object> conf = Db.one(c, "SELECT AVG(match_pct) avgMatch,SUM(match_pct<70) low,COUNT(*) n FROM recommendations WHERE match_pct IS NOT NULL");
        d.put("avgMatchPct", conf == null || conf.get("avgMatch") == null ? null : Sizing.round1(((Number) conf.get("avgMatch")).doubleValue()));
        long n = conf == null ? 0 : ((Number) conf.get("n")).longValue();
        d.put("lowMatchShare", n > 0 ? Sizing.round1(((Number) conf.get("low")).doubleValue() * 100.0 / n) : null);
        d.put("weekly", Db.rows(c, "SELECT MIN(DATE(created_at)) startDay,COUNT(*) n,SUM(fit_result='TRUE') trueN,SUM(fit_result='TIGHT') tightN,SUM(fit_result='LOOSE') looseN FROM recommendation_feedback WHERE fit_result IS NOT NULL AND created_at >= NOW() - INTERVAL 8 WEEK GROUP BY YEARWEEK(created_at,1) ORDER BY YEARWEEK(created_at,1)"));
        d.put("byBrand", Db.rows(c, "SELECT b.name brand,COUNT(*) n,SUM(f.fit_result='TRUE') trueN,SUM(f.fit_result='TIGHT') tightN,SUM(f.fit_result='LOOSE') looseN FROM recommendation_feedback f JOIN products p ON p.id=f.product_id JOIN brands b ON b.id=p.brand_id WHERE f.fit_result IS NOT NULL GROUP BY b.id,b.name ORDER BY n DESC"));
        d.put("models", Db.rows(c, "SELECT id,version,status,adjust_cm adjustCm,samples,tight_n tightN,true_n trueN,loose_n looseN,note,created_at createdAt FROM ml_models ORDER BY version DESC"));
        d.put("pose", "Photo measurement uses Google MediaPipe Pose (pretrained, runs in the shopper's browser). It is not retrained here. What retraining updates is FitNova's fit calibration, learned from shopper feedback.");
        return d;
    }

    static void mlMonitor(HttpExchange x) throws Exception {
        method(x, "GET");
        require(x, Platform.AZITA_TECH);
        try (Connection c = Database.connect()) { send(x, 200, monitor(c)); }
    }

    /** Retraining extends monitoring: when the monitor shows shoppers finding sizes too tight or too loose, the calibration is updated. */
    static void retrain(HttpExchange x) throws Exception {
        method(x, "POST");
        FitNovaServer.Auth me = require(x, Platform.AZITA_TECH);
        boolean preview = bool(body(x), "preview");
        try (Connection c = Database.connect()) {
            long[] n = feedbackCounts(c, sinceActive(c));
            long samples = n[0] + n[1] + n[2];
            if (samples < 5) throw new IllegalArgumentException("Need at least 5 new fit feedback entries since the active model was trained. There are " + samples + ".");
            double tightRate = n[0] / (double) samples, looseRate = n[2] / (double) samples;
            double prev = Sizing.calibrationCm;
            double step = Math.max(-2, Math.min(2, (tightRate - looseRate) * 3.0));   // one retrain never moves the calibration by more than 2 cm
            double next = Math.max(-4, Math.min(4, Sizing.round1(prev + step)));
            String note = "Learned from " + samples + " feedback entries: " + Math.round(tightRate * 100) + "% too tight, " + Math.round(n[1] * 100.0 / samples) + "% true to size, " + Math.round(looseRate * 100) + "% too loose.";
            if (preview) { send(x, 200, Map.of("preview", true, "previousCm", prev, "nextCm", next, "samples", samples, "note", note)); return; }
            long version = Db.num(c, "SELECT COALESCE(MAX(version),0)+1 FROM ml_models");
            c.setAutoCommit(false);
            try {
                Db.exec(c, "UPDATE ml_models SET status='ARCHIVED' WHERE status='ACTIVE'");
                Db.insert(c, "INSERT INTO ml_models(version,status,adjust_cm,samples,tight_n,true_n,loose_n,note,trained_by) VALUES(?,'ACTIVE',?,?,?,?,?,?,?)", version, next, samples, n[0], n[1], n[2], note, me.id());
                Platform.audit(c, me.id(), me.role(), "MODEL_RETRAINED", "v" + version + " calibration " + next + " cm");
                c.commit(); c.setAutoCommit(true);
            } catch (Exception e) { c.rollback(); throw e; }
            Sizing.calibrationCm = next;
            send(x, 200, Map.of("version", version, "message", "Model v" + version + " is live with a " + String.format(Locale.US, "%+.1f", next) + " cm calibration. " + note));
        }
    }

    static void activateModel(HttpExchange x) throws Exception {
        method(x, "POST");
        FitNovaServer.Auth me = require(x, Platform.AZITA_TECH);
        long id = lng(body(x), "id");
        try (Connection c = Database.connect()) {
            Map<String, Object> m = Db.one(c, "SELECT version FROM ml_models WHERE id=?", id);
            if (m == null) throw new ApiException(404, "That model version was not found.");
            Db.exec(c, "UPDATE ml_models SET status=IF(id=?,'ACTIVE','ARCHIVED')", id);
            loadCalibration(c);
            Platform.audit(c, me.id(), me.role(), "MODEL_ACTIVATED", "v" + m.get("version"));
            send(x, 200, Map.of("message", "Model v" + m.get("version") + " is live again."));
        }
    }

    // ----------------------------------------------------- infrastructure
    static void infra(HttpExchange x) throws Exception {
        method(x, "GET");
        require(x, Platform.AZITA_TECH);
        Map<String, Object> d = new LinkedHashMap<>();
        Runtime rt = Runtime.getRuntime();
        long maxMem = rt.maxMemory(), usedMem = rt.totalMemory() - rt.freeMemory();
        Map<String, Object> jvm = new LinkedHashMap<>();
        jvm.put("java", System.getProperty("java.version")); jvm.put("os", System.getProperty("os.name") + " " + System.getProperty("os.version"));
        jvm.put("cpus", rt.availableProcessors()); jvm.put("threads", Thread.activeCount());
        jvm.put("memUsedMb", usedMem / 1048576); jvm.put("memMaxMb", maxMem / 1048576);
        double load = ManagementFactory.getOperatingSystemMXBean().getSystemLoadAverage();
        jvm.put("load", load < 0 ? null : Sizing.round1(load));
        d.put("jvm", jvm);
        File web = WEB.toFile();
        d.put("disk", Map.of("freeGb", Sizing.round1(web.getUsableSpace() / 1073741824.0), "totalGb", Sizing.round1(web.getTotalSpace() / 1073741824.0)));
        long up = System.currentTimeMillis() - Platform.STARTED;
        long reqs = Platform.REQUESTS.get(), errs = Platform.ERRORS.get();
        long now = System.currentTimeMillis();
        d.put("server", Map.of("port", System.getenv().getOrDefault("FITNOVA_PORT", "8080"), "uptimeSeconds", up / 1000, "requests", reqs, "errors", errs, "sessions", SESSIONS.values().stream().filter(s -> s.expires() > now).count()));
        d.put("recentErrors", Platform.RECENT_ERRORS.stream().map(e -> Map.of("at", e[0], "path", e[1], "message", e[2])).toList());

        List<Map<String, Object>> services = new ArrayList<>();
        Map<String, Object> db = new LinkedHashMap<>();
        long t0 = System.nanoTime();
        try (Connection c = Database.connect()) {
            Db.num(c, "SELECT 1");
            long ms = (System.nanoTime() - t0) / 1_000_000;
            db.put("up", true); db.put("latencyMs", ms); db.put("version", Db.one(c, "SELECT VERSION() v").get("v"));
            Map<String, Object> tables = new LinkedHashMap<>();
            for (String t : List.of("users", "brands", "products", "size_chart", "recommendations", "recommendation_feedback", "orders", "exchange_requests", "booth_locations", "support_tickets", "audit_log"))
                tables.put(t, Db.num(c, "SELECT COUNT(*) FROM " + t));
            db.put("tables", tables);
            services.add(svc("Database", true, "Answered in " + ms + " ms"));
        } catch (Exception e) { db.put("up", false); services.add(svc("Database", false, e.getMessage() == null ? "Not reachable" : e.getMessage())); }
        d.put("database", db);
        services.add(svc("Web server", true, "Listening on port " + System.getenv().getOrDefault("FITNOVA_PORT", "8080")));
        boolean pose = java.nio.file.Files.exists(WEB.resolve("vendor/mediapipe/pose/pose_landmark_full.tflite"));
        services.add(svc("Pose model files", pose, pose ? "Bundled and served from this server" : "Missing from web/vendor/mediapipe/pose"));
        services.add(svc("Brand API (v1)", true, "POST /api/v1/recommend"));
        d.put("services", services);
        send(x, 200, d);
    }

    private static Map<String, Object> svc(String name, boolean up, String detail) { return Map.of("name", name, "up", up, "detail", detail); }

    // ----------------------------------------------------------------- overview
    static void overview(HttpExchange x) throws Exception {
        method(x, "GET");
        require(x, Platform.AZITA_TECH);
        try (Connection c = Database.connect()) {
            Map<String, Object> m = monitor(c);
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("ticketsOpen", Db.num(c, "SELECT COUNT(*) FROM support_tickets WHERE status='OPEN'"));
            d.put("ticketsInProgress", Db.num(c, "SELECT COUNT(*) FROM support_tickets WHERE status='IN_PROGRESS'"));
            d.put("ticketsHigh", Db.num(c, "SELECT COUNT(*) FROM support_tickets WHERE status<>'RESOLVED' AND priority='HIGH'"));
            d.put("integrationsConnected", Db.num(c, "SELECT COUNT(*) FROM brand_integrations i JOIN brands b ON b.id=i.brand_id WHERE i.status='CONNECTED' AND b.status='ACTIVE'"));
            d.put("integrationsTotal", Db.num(c, "SELECT COUNT(*) FROM brands WHERE status<>'SUSPENDED'"));
            d.put("boothsActive", Db.num(c, "SELECT COUNT(*) FROM booth_locations WHERE status='ACTIVE'"));
            d.put("boothsMaintenance", Db.num(c, "SELECT COUNT(*) FROM booth_locations WHERE status='MAINTENANCE'"));
            d.put("trueRate30", m.get("trueRate30")); d.put("alert", m.get("alert")); d.put("readyToRetrain", m.get("readyToRetrain")); d.put("thresholdPct", m.get("thresholdPct"));
            d.put("calibrationCm", m.get("calibrationCm"));
            d.put("modelVersion", Db.num(c, "SELECT COALESCE(MAX(version),0) FROM ml_models WHERE status='ACTIVE'"));
            long t0 = System.nanoTime(); Db.num(c, "SELECT 1");
            d.put("dbMs", (System.nanoTime() - t0) / 1_000_000);
            d.put("uptimeSeconds", (System.currentTimeMillis() - Platform.STARTED) / 1000);
            d.put("errors", Platform.ERRORS.get());
            d.put("urgent", Db.rows(c, "SELECT t.id,t.subject,t.priority,t.status,b.name brand FROM support_tickets t JOIN brands b ON b.id=t.brand_id WHERE t.status<>'RESOLVED' ORDER BY FIELD(t.priority,'HIGH','NORMAL','LOW'),t.id DESC LIMIT 5"));
            send(x, 200, d);
        }
    }
}
