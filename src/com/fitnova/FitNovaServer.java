package com.fitnova;

import com.google.gson.*;
import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.SecureRandom;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;

public class FitNovaServer {
    static final Gson GSON = new GsonBuilder().serializeNulls().create();
    record Session(long userId, long expires) {}
    static final Map<String, Session> SESSIONS = new ConcurrentHashMap<>();
    private static final int PORT = Integer.parseInt(System.getenv().getOrDefault("FITNOVA_PORT", System.getenv().getOrDefault("PORT", "8080")));
    static final Path WEB = Paths.get("web").toAbsolutePath().normalize();

    private static final Map<String, String> MIME = Map.ofEntries(
        Map.entry("html", "text/html; charset=utf-8"), Map.entry("css", "text/css; charset=utf-8"),
        Map.entry("js", "application/javascript; charset=utf-8"), Map.entry("json", "application/json; charset=utf-8"),
        Map.entry("svg", "image/svg+xml"), Map.entry("png", "image/png"), Map.entry("jpg", "image/jpeg"),
        Map.entry("jpeg", "image/jpeg"), Map.entry("webp", "image/webp"), Map.entry("gif", "image/gif"),
        Map.entry("ico", "image/x-icon"), Map.entry("woff2", "font/woff2"), Map.entry("wasm", "application/wasm"), Map.entry("txt", "text/plain; charset=utf-8"));

    public static void main(String[] args) throws Exception {
        try {
            Schema.ensure();
        } catch (Exception e) {
            System.out.println("WARNING: could not prepare the database (" + e.getMessage() + ").");
            System.out.println("Check MySQL is running and FITNOVA_DB_PASSWORD is set. The site will start, but data features need the database.");
        }
        HttpServer server = HttpServer.create(new InetSocketAddress("0.0.0.0", PORT), 0);
        server.createContext("/api/", FitNovaServer::api);
        server.createContext("/", FitNovaServer::staticFile);
        server.setExecutor(Executors.newFixedThreadPool(16));
        server.start();
        System.out.println("FitNova is running: http://localhost:" + PORT);
        System.out.println("Web root: " + WEB);
    }

    // ------------------------------------------------------------- static files
    private static void staticFile(HttpExchange x) throws IOException {
        String path = x.getRequestURI().getPath();
        if (path.equals("/")) path = "/index.html";
        Path file = WEB.resolve(path.substring(1)).normalize();
        if (!file.startsWith(WEB) || !Files.exists(file) || Files.isDirectory(file)) { sendText(x, 404, "Not found"); return; }
        String name = file.getFileName().toString();
        String ext = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) : "";
        String type = MIME.getOrDefault(ext, "application/octet-stream");
        byte[] data = Files.readAllBytes(file);
        x.getResponseHeaders().set("Content-Type", type);
        x.getResponseHeaders().set("Cache-Control", "no-cache");
        x.sendResponseHeaders(200, data.length);
        try (OutputStream o = x.getResponseBody()) { o.write(data); }
    }

    // ------------------------------------------------------------------- routing
    private static void api(HttpExchange x) throws IOException {
        cors(x);
        if (x.getRequestMethod().equalsIgnoreCase("OPTIONS")) { x.sendResponseHeaders(204, -1); return; }
        String p = x.getRequestURI().getPath();
        Platform.REQUESTS.incrementAndGet();
        try {
            switch (p) {
                case "/api/health" -> send(x, 200, Map.of("status", "ok", "application", "FitNova Java Web"));
                case "/api/auth/register" -> register(x);
                case "/api/auth/login" -> login(x);
                case "/api/auth/logout" -> logout(x);
                case "/api/me" -> me(x);
                case "/api/products" -> products(x);
                case "/api/products/detail" -> ShopApi.productDetail(x);
                case "/api/brands" -> ShopApi.brands(x);
                case "/api/photos" -> ShopApi.photos(x);
                case "/api/profile" -> AccountApi.profile(x);
                case "/api/recommendations" -> AccountApi.history(x);
                case "/api/privacy" -> AccountApi.privacy(x);
                case "/api/privacy/consent" -> AccountApi.consent(x);
                case "/api/privacy/delete-data" -> AccountApi.deleteData(x);
                case "/api/fit/estimate" -> estimate(x);
                case "/api/fit/recommend" -> recommend(x);
                case "/api/color/advice" -> colorAdvice(x);
                case "/api/designs" -> designs(x);
                case "/api/saved" -> saved(x);
                                case "/api/feedback" -> feedback(x);
                case "/api/orders" -> ShopApi.orders(x);
                case "/api/gifts" -> ShopApi.gifts(x);
                case "/api/gifts/manual" -> ShopApi.giftManual(x);
                case "/api/gifts/public" -> ShopApi.giftPublic(x);
                case "/api/gifts/respond" -> ShopApi.giftRespond(x);
                case "/api/exchanges" -> ShopApi.exchanges(x);
                // ---- brand admin panel
                case "/api/brand/overview" -> BrandApi.overview(x);
                case "/api/brand/feedback" -> BrandApi.feedback(x);
                case "/api/brand/options" -> BrandApi.options(x);
                case "/api/brand/products" -> BrandApi.products(x);
                case "/api/brand/products/toggle" -> BrandApi.toggleProduct(x);
                case "/api/brand/products/update" -> BrandApi.updateProduct(x);
                case "/api/brand/products/delete" -> BrandApi.deleteProduct(x);
                case "/api/brand/sizechart" -> BrandApi.sizeChart(x);
                case "/api/brand/sizechart/validate" -> BrandApi.validateChart(x);
                case "/api/brand/sizechart/rollback" -> BrandApi.rollback(x);
                case "/api/brand/exchanges" -> BrandApi.exchanges(x);
                case "/api/brand/exchanges/decide" -> BrandApi.decideExchange(x);
                case "/api/brand/booths" -> BrandApi.booths(x);
                case "/api/brand/booths/issue" -> BrandApi.reportIssue(x);
                case "/api/brand/integration" -> BrandApi.integration(x);
                case "/api/brand/profile" -> BrandApi.profile(x);
                case "/api/brand/images" -> BrandApi.images(x);
                // ---- AZITA admin
                case "/api/company/analytics" -> CompanyApi.analytics(x);
                case "/api/company/users" -> CompanyApi.users(x);
                case "/api/company/users/action" -> CompanyApi.userAction(x);
                case "/api/company/users/create" -> CompanyApi.createStaff(x);
                case "/api/company/settings" -> CompanyApi.settings(x);
                case "/api/company/privacy" -> CompanyApi.privacy(x);
                case "/api/company/privacy/purge" -> CompanyApi.purge(x);
                case "/api/company/privacy/signout-all" -> CompanyApi.signOutAll(x);
                case "/api/company/brands" -> CompanyApi.brands(x);
                case "/api/company/brands/update" -> CompanyApi.updateBrand(x);
                case "/api/company/contracts" -> CompanyApi.contracts(x);
                case "/api/company/contracts/update" -> CompanyApi.updateContract(x);
                // ---- AZITA tech team
                case "/api/tech/overview" -> TechApi.overview(x);
                case "/api/tech/tickets" -> TechApi.tickets(x);
                case "/api/tech/tickets/update" -> TechApi.updateTicket(x);
                case "/api/tech/booths" -> TechApi.booths(x);
                case "/api/tech/booths/status" -> TechApi.boothStatus(x);
                case "/api/tech/integrations" -> TechApi.integrations(x);
                case "/api/tech/integrations/save" -> TechApi.saveIntegration(x);
                case "/api/tech/integrations/key" -> TechApi.rotateKey(x);
                case "/api/tech/integrations/test" -> TechApi.testIntegration(x);
                case "/api/tech/ml" -> TechApi.mlMonitor(x);
                case "/api/tech/ml/retrain" -> TechApi.retrain(x);
                case "/api/tech/ml/activate" -> TechApi.activateModel(x);
                case "/api/tech/infra" -> TechApi.infra(x);
                // ---- public API that partner brand sites call with their API key
                case "/api/v1/ping" -> TechApi.v1Ping(x);
                case "/api/v1/recommend" -> TechApi.v1Recommend(x);
                case "/api/dsa/demo" -> dsaDemo(x);
                default -> send(x, 404, Map.of("error", "API endpoint not found"));
            }
        } catch (ApiException e) {
            Map<String, Object> err = new LinkedHashMap<>();
            err.put("error", e.getMessage());
            if (!e.details.isEmpty()) err.put("details", e.details);
            if (e.status >= 500) Platform.error(p, e.getMessage());
            send(x, e.status, err);
        } catch (IllegalArgumentException e) {
            send(x, 400, Map.of("error", safe(e)));
        } catch (SQLException e) {
            e.printStackTrace();
            Platform.error(p, "Database error: " + e.getMessage());
            send(x, 500, Map.of("error", "Database error. Check MySQL connection and schema.sql."));
        } catch (Exception e) {
            e.printStackTrace();
            Platform.error(p, safe(e));
            send(x, 500, Map.of("error", safe(e)));
        }
    }

    // ------------------------------------------------------------------- helpers
    private static void cors(HttpExchange x) {
        x.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        x.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type, Authorization, X-Api-Key");
        x.getResponseHeaders().set("Access-Control-Allow-Methods", "GET,POST,PUT,DELETE,OPTIONS");
    }
    static void send(HttpExchange x, int status, Object value) throws IOException {
        byte[] b = GSON.toJson(value).getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        x.sendResponseHeaders(status, b.length);
        try (OutputStream o = x.getResponseBody()) { o.write(b); }
    }
    static void sendText(HttpExchange x, int status, String s) throws IOException {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        x.sendResponseHeaders(status, b.length);
        try (OutputStream o = x.getResponseBody()) { o.write(b); }
    }
    static JsonObject body(HttpExchange x) throws IOException {
        try (InputStream in = x.getRequestBody()) {
            String s = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return s.isBlank() ? new JsonObject() : JsonParser.parseString(s).getAsJsonObject();
        }
    }
    static String str(JsonObject j, String k, String d) { return j.has(k) && !j.get(k).isJsonNull() ? j.get(k).getAsString() : d; }
    static double num(JsonObject j, String k) { try { return j.get(k).getAsDouble(); } catch (Exception e) { return 0; } }
    static long lng(JsonObject j, String k) { try { return j.get(k).getAsLong(); } catch (Exception e) { return 0; } }
    static boolean bool(JsonObject j, String k) { try { return j.get(k).getAsBoolean(); } catch (Exception e) { return false; } }
    static void method(HttpExchange x, String m) { if (!x.getRequestMethod().equalsIgnoreCase(m)) throw new ApiException(405, "Use " + m + " for this request."); }
    static boolean is(HttpExchange x, String m) { return x.getRequestMethod().equalsIgnoreCase(m); }
    static String safe(Exception e) { String m = e.getMessage(); return m == null ? "Request could not be completed" : m; }
    static String token() { byte[] b = new byte[32]; new SecureRandom().nextBytes(b); return Base64.getUrlEncoder().withoutPadding().encodeToString(b); }
    static String ts(ResultSet r, String col) throws SQLException { Timestamp t = r.getTimestamp(col); return t == null ? null : t.toInstant().toString(); }

    static long userId(HttpExchange x) {
        String h = x.getRequestHeaders().getFirst("Authorization");
        if (h == null || !h.startsWith("Bearer ")) throw new ApiException(401, "Please log in first.");
        Session s = SESSIONS.get(h.substring(7));
        if (s == null) throw new ApiException(401, "Session expired. Please log in again.");
        if (s.expires() < System.currentTimeMillis()) { SESSIONS.remove(h.substring(7)); throw new ApiException(401, "Session expired. Please log in again."); }
        return s.userId();
    }

    /** Who is calling: loaded fresh from the database so a suspended or re-assigned account takes effect immediately. */
    record Auth(long id, String role, long brandId, String name) {}

    static Auth auth(HttpExchange x) throws SQLException {
        long uid = userId(x);
        try (Connection c = Database.connect(); PreparedStatement p = c.prepareStatement("SELECT role,brand_id,status,full_name FROM users WHERE id=?")) {
            p.setLong(1, uid);
            try (ResultSet r = p.executeQuery()) {
                if (!r.next() || !"ACTIVE".equals(r.getString(3))) { SESSIONS.values().removeIf(v -> v.userId() == uid); throw new ApiException(401, "This account is not active. Contact AZITA support."); }
                return new Auth(uid, r.getString(1), r.getLong(2), r.getString(4));
            }
        }
    }

    /** Allows only the listed roles. Everyone else gets 403 (401 when not signed in). */
    static Auth require(HttpExchange x, String... roles) throws SQLException {
        Auth a = auth(x);
        if (!Arrays.asList(roles).contains(a.role())) throw new ApiException(403, "This area is not available for your account type.");
        return a;
    }

    /** A brand admin always works on exactly one brand: the one their account is linked to. */
    static Auth requireBrand(HttpExchange x) throws SQLException {
        Auth a = require(x, Platform.BRAND_ADMIN);
        if (a.brandId() <= 0) throw new ApiException(403, "Your account is not linked to a brand yet. Ask AZITA support.");
        return a;
    }

    static String param(HttpExchange x, String key) {
        String query = x.getRequestURI().getRawQuery();
        if (query == null) return "";
        for (String part : query.split("&")) {
            String[] kv = part.split("=", 2);
            if (kv.length == 2 && URLDecoder.decode(kv[0], StandardCharsets.UTF_8).equals(key)) return URLDecoder.decode(kv[1], StandardCharsets.UTF_8);
        }
        return "";
    }
    static long longParam(HttpExchange x, String key) { try { return Long.parseLong(param(x, key)); } catch (NumberFormatException e) { return 0; } }

    // ---------------------------------------------------------------------- auth
    private static Map<String, Object> userMap(long id, String name, String email, String role, long brandId, String brandName) {
        Map<String, Object> u = new LinkedHashMap<>();
        u.put("id", id); u.put("fullName", name); u.put("email", email); u.put("role", role);
        u.put("brandId", brandId > 0 ? brandId : null); u.put("brandName", brandName); u.put("panel", Platform.panelFor(role));
        return u;
    }

    private static String newSession(Connection c, long uid) throws SQLException {
        String t = token();
        SESSIONS.put(t, new Session(uid, System.currentTimeMillis() + Platform.integer(c, "session_hours") * 3600_000L));
        return t;
    }

    private static void register(HttpExchange x) throws Exception {
        method(x, "POST");
        JsonObject j = body(x);
        String name = str(j, "fullName", "").trim(), email = str(j, "email", "").trim().toLowerCase(), pass = str(j, "password", "");
        try (Connection c = Database.connect()) {
            if (!Platform.bool(c, "registration_open")) throw new ApiException(403, "New accounts are paused right now. Please try again later.");
            int minPw = Platform.integer(c, "min_password_length");
            if (name.isBlank() || !email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$") || pass.length() < minPw)
                throw new IllegalArgumentException("Enter your name, a valid email and a password of at least " + minPw + " characters.");
            try (PreparedStatement p = c.prepareStatement("INSERT INTO users(full_name,email,password_hash) VALUES(?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
                p.setString(1, name); p.setString(2, email); p.setString(3, PasswordUtil.hash(pass));
                try { p.executeUpdate(); } catch (SQLIntegrityConstraintViolationException dup) { throw new IllegalArgumentException("An account with this email already exists. Try signing in."); }
                try (ResultSet r = p.getGeneratedKeys()) {
                    r.next();
                    long id = r.getLong(1);
                    send(x, 201, Map.of("token", newSession(c, id), "user", userMap(id, name, email, Platform.SHOPPER, 0, null)));
                }
            }
        }
    }

    private static void login(HttpExchange x) throws Exception {
        method(x, "POST");
        JsonObject j = body(x);
        String email = str(j, "email", "").trim().toLowerCase(), pass = str(j, "password", "");
        try (Connection c = Database.connect(); PreparedStatement p = c.prepareStatement(
                "SELECT u.id,u.full_name,u.email,u.password_hash,u.role,u.status,u.brand_id,b.name FROM users u LEFT JOIN brands b ON b.id=u.brand_id WHERE u.email=?")) {
            p.setString(1, email);
            try (ResultSet r = p.executeQuery()) {
                if (!r.next() || !PasswordUtil.verify(pass, r.getString("password_hash"))) throw new IllegalArgumentException("Incorrect email or password.");
                if (!"ACTIVE".equals(r.getString("status"))) throw new ApiException(403, "This account is suspended. Contact AZITA support.");
                long id = r.getLong("id");
                String role = r.getString("role");
                try (PreparedStatement u = c.prepareStatement("UPDATE users SET last_login=NOW() WHERE id=?")) { u.setLong(1, id); u.executeUpdate(); }
                if (!Platform.SHOPPER.equals(role)) Platform.audit(c, id, role, "SIGN_IN", email);
                send(x, 200, Map.of("token", newSession(c, id), "user", userMap(id, r.getString("full_name"), email, role, r.getLong("brand_id"), r.getString(8))));
            }
        }
    }

    private static void logout(HttpExchange x) throws IOException {
        method(x, "POST");
        String h = x.getRequestHeaders().getFirst("Authorization");
        if (h != null && h.startsWith("Bearer ")) SESSIONS.remove(h.substring(7));
        send(x, 200, Map.of("message", "Logged out"));
    }

    private static void me(HttpExchange x) throws Exception {
        method(x, "GET");
        long uid = userId(x);
        try (Connection c = Database.connect(); PreparedStatement p = c.prepareStatement("SELECT u.id,u.full_name,u.email,u.role,u.status,u.brand_id,b.name FROM users u LEFT JOIN brands b ON b.id=u.brand_id WHERE u.id=?")) {
            p.setLong(1, uid);
            try (ResultSet r = p.executeQuery()) {
                if (!r.next() || !"ACTIVE".equals(r.getString(5))) throw new ApiException(401, "Session expired. Please log in again.");
                send(x, 200, userMap(r.getLong(1), r.getString(2), r.getString(3), r.getString(4), r.getLong(6), r.getString(7)));
            }
        }
    }

    // ------------------------------------------------------------------ products
    private static void products(HttpExchange x) throws Exception {
        method(x, "GET");
        String q = param(x, "search"), cat = param(x, "category"), aud = param(x, "audience");
        if (cat.isBlank()) cat = "All";
        if (aud.isBlank()) aud = "All";
        List<Map<String, Object>> rows = new ArrayList<>();
        try (Connection c = Database.connect(); PreparedStatement p = c.prepareStatement(
                "SELECT p.id,p.name,p.category,p.audience,p.description,p.price,p.image_url,b.name brand,b.id brand_id FROM products p JOIN brands b ON b.id=p.brand_id WHERE p.active=1 AND b.status='ACTIVE' AND p.name LIKE ? AND (?='All' OR p.category=?) AND (?='All' OR p.audience=?) ORDER BY p.id DESC")) {
            p.setString(1, "%" + q + "%"); p.setString(2, cat); p.setString(3, cat); p.setString(4, aud); p.setString(5, aud);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) rows.add(ShopApi.productRow(r));
            }
        }
        DsaStructures.mergeSort(rows, Comparator.comparing(a -> String.valueOf(a.get("name")), String.CASE_INSENSITIVE_ORDER));
        send(x, 200, rows);
    }

    // ----------------------------------------------------------------------- fit
    private static void estimate(HttpExchange x) throws Exception {
        method(x, "POST");
        JsonObject j = body(x);
        Double quality = j.has("photoQuality") && !j.get("photoQuality").isJsonNull() ? j.get("photoQuality").getAsDouble() : null;
        JsonObject photo = j.has("photo") && j.get("photo").isJsonObject() ? j.getAsJsonObject("photo") : null;
        send(x, 200, Sizing.estimate(num(j, "heightCm"), str(j, "audience", "Women"), str(j, "build", "average"), quality, bool(j, "looseClothes"), photo));
    }

    private static void recommend(HttpExchange x) throws Exception {
        method(x, "POST");
        long uid = userId(x);
        JsonObject j = body(x);
        long pid = lng(j, "productId");
        double bust = num(j, "bustCm"), waist = num(j, "waistCm"), hips = num(j, "hipsCm");
        if (pid <= 0 || bust <= 0 || waist <= 0 || hips <= 0)
            throw new IllegalArgumentException("Select a product and enter bust, waist and hip measurements in centimetres.");
        boolean loose = str(j, "fitPreference", "REGULAR").equalsIgnoreCase("LOOSE");
        try (Connection c = Database.connect()) {
            List<Sizing.Row> chart = Sizing.chart(c, pid);
            if (chart.isEmpty()) throw new IllegalArgumentException("No size chart is available for this product yet.");
            Map<String, Object> out = Sizing.recommend(chart, bust, waist, hips, loose);
            int version = 1;
            String audience = "Women", category = "";
            try (PreparedStatement p = c.prepareStatement("SELECT chart_version,audience,category FROM products WHERE id=?")) {
                p.setLong(1, pid);
                try (ResultSet r = p.executeQuery()) { if (r.next()) { version = r.getInt(1); audience = r.getString(2); category = r.getString(3); } }
            }
            long recId;
            try (PreparedStatement p = c.prepareStatement("INSERT INTO recommendations(user_id,product_id,size_label,score,explanation,chart_version,alt_size,match_pct) VALUES(?,?,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
                p.setLong(1, uid); p.setLong(2, pid); p.setString(3, (String) out.get("size")); p.setDouble(4, (Double) out.get("score"));
                p.setString(5, (String) out.get("explanation")); p.setInt(6, version); p.setString(7, (String) out.get("altSize")); p.setDouble(8, (Double) out.get("matchPct"));
                p.executeUpdate();
                try (ResultSet r = p.getGeneratedKeys()) { r.next(); recId = r.getLong(1); }
            }
            out.put("recommendationId", recId);
            out.put("chartVersion", version);
            out.put("brandSizes", ShopApi.brandSizes(c, audience, category, bust, waist, hips, loose));
            if (bool(j, "saveToProfile")) AccountApi.saveMeasurements(c, uid, bust, waist, hips, num(j, "heightCm"), loose ? "LOOSE" : "REGULAR");
            send(x, 200, out);
        }
    }

    private static void colorAdvice(HttpExchange x) throws IOException {
        method(x, "POST");
        JsonObject j = body(x);
        String tone = str(j, "undertone", "neutral").toLowerCase();
        List<String> colors = switch (tone) {
            case "warm" -> List.of("Olive", "Mustard", "Terracotta", "Cream", "Warm brown", "Coral");
            case "cool" -> List.of("Navy", "Lavender", "Emerald", "Berry", "Icy blue", "Rose");
            default -> List.of("Teal", "Dusty rose", "Soft white", "Sage", "Mauve", "Charcoal");
        };
        send(x, 200, Map.of("undertone", tone, "palette", colors, "note", "This is a rule-based style suggestion, not automated skin-tone detection."));
    }

    // ------------------------------------------------------------------- designs
    private static void designs(HttpExchange x) throws Exception {
        long uid = userId(x);
        if (is(x, "GET")) {
            List<Map<String, Object>> out = new ArrayList<>();
            try (Connection c = Database.connect(); PreparedStatement p = c.prepareStatement("SELECT id,design_name,top_color,bottom_color,layer_color,figure,style_name,notes,created_at FROM design_sessions WHERE user_id=? ORDER BY id DESC")) {
                p.setLong(1, uid);
                try (ResultSet r = p.executeQuery()) {
                    while (r.next()) {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("id", r.getLong("id")); m.put("designName", r.getString("design_name")); m.put("topColor", r.getString("top_color"));
                        m.put("bottomColor", r.getString("bottom_color")); m.put("layerColor", r.getString("layer_color")); m.put("figure", r.getString("figure"));
                        m.put("styleName", r.getString("style_name")); m.put("notes", r.getString("notes")); m.put("createdAt", ts(r, "created_at"));
                        out.add(m);
                    }
                }
            }
            send(x, 200, out);
        } else if (is(x, "DELETE")) {
            try (Connection c = Database.connect(); PreparedStatement p = c.prepareStatement("DELETE FROM design_sessions WHERE id=? AND user_id=?")) {
                p.setLong(1, longParam(x, "id")); p.setLong(2, uid); p.executeUpdate();
                send(x, 200, Map.of("message", "Look deleted"));
            }
        } else {
            method(x, "POST");
            JsonObject j = body(x);
            try (Connection c = Database.connect(); PreparedStatement p = c.prepareStatement("INSERT INTO design_sessions(user_id,design_name,top_color,bottom_color,layer_color,figure,style_name,notes) VALUES(?,?,?,?,?,?,?,?)")) {
                p.setLong(1, uid); p.setString(2, str(j, "designName", "My outfit")); p.setString(3, str(j, "topColor", "Ivory")); p.setString(4, str(j, "bottomColor", "Denim"));
                p.setString(5, str(j, "layerColor", "Olive")); p.setString(6, str(j, "figure", "f")); p.setString(7, str(j, "styleName", "Everyday")); p.setString(8, str(j, "notes", ""));
                p.executeUpdate();
                send(x, 201, Map.of("message", "Design saved"));
            }
        }
    }

    // --------------------------------------------------------------------- saved
    private static void saved(HttpExchange x) throws Exception {
        long uid = userId(x);
        if (is(x, "GET")) {
            List<Map<String, Object>> out = new ArrayList<>();
            try (Connection c = Database.connect(); PreparedStatement p = c.prepareStatement("SELECT p.id,p.name,p.category,p.audience,p.price,p.image_url FROM saved_products s JOIN products p ON p.id=s.product_id WHERE s.user_id=? ORDER BY s.created_at DESC")) {
                p.setLong(1, uid);
                try (ResultSet r = p.executeQuery()) {
                    while (r.next()) {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("id", r.getLong("id")); m.put("name", r.getString("name")); m.put("category", r.getString("category"));
                        m.put("audience", r.getString("audience")); m.put("price", r.getBigDecimal("price")); m.put("imageUrl", r.getString("image_url"));
                        out.add(m);
                    }
                }
            }
            send(x, 200, out);
        } else if (is(x, "DELETE")) {
            try (Connection c = Database.connect(); PreparedStatement p = c.prepareStatement("DELETE FROM saved_products WHERE user_id=? AND product_id=?")) {
                p.setLong(1, uid); p.setLong(2, longParam(x, "productId")); p.executeUpdate();
                send(x, 200, Map.of("message", "Removed from saved pieces"));
            }
        } else {
            method(x, "POST");
            long pid = lng(body(x), "productId");
            try (Connection c = Database.connect(); PreparedStatement p = c.prepareStatement("INSERT IGNORE INTO saved_products(user_id,product_id) VALUES(?,?)")) {
                p.setLong(1, uid); p.setLong(2, pid); p.executeUpdate();
                send(x, 200, Map.of("message", "Product saved"));
            }
        }
    }

    // ------------------------------------------------------------------ feedback
    private static void feedback(HttpExchange x) throws Exception {
        method(x, "POST");
        long uid = userId(x);
        JsonObject j = body(x);
        String fit = str(j, "fitResult", "").toUpperCase();
        if (!fit.isEmpty() && !List.of("TIGHT", "TRUE", "LOOSE").contains(fit)) throw new IllegalArgumentException("Choose too tight, true to size or too loose.");
        int rating = (int) num(j, "rating");
        if (rating == 0 && !fit.isEmpty()) rating = fit.equals("TRUE") ? 5 : fit.equals("LOOSE") ? 3 : 2;
        if (rating < 1 || rating > 5) throw new IllegalArgumentException("Rating must be from 1 to 5.");
        try (Connection c = Database.connect(); PreparedStatement p = c.prepareStatement("INSERT INTO recommendation_feedback(user_id,product_id,rating,comment,fit_result,recommendation_id) VALUES(?,?,?,?,?,?)")) {
            p.setLong(1, uid); p.setLong(2, lng(j, "productId")); p.setInt(3, rating); p.setString(4, str(j, "comment", ""));
            p.setString(5, fit.isEmpty() ? null : fit);
            long rid = lng(j, "recommendationId");
            if (rid > 0) p.setLong(6, rid); else p.setNull(6, Types.BIGINT);
            p.executeUpdate();
            send(x, 201, Map.of("message", "Thank you for your feedback"));
        }
    }

    // ------------------------------------------------------------------- DSA demo
    private static void dsaDemo(HttpExchange x) throws IOException {
        method(x, "GET");
        DsaStructures.HashTable<String, String> table = new DsaStructures.HashTable<>(11);
        table.put("fit", "Size matching");
        table.put("style", "Outfit suggestions");
        DsaStructures.ProductTree tree = new DsaStructures.ProductTree();
        tree.insert(20, "Shirt"); tree.insert(10, "Trousers"); tree.insert(30, "Dress");
        DsaStructures.MaxHeap<Integer> heap = new DsaStructures.MaxHeap<>(Integer::compare);
        heap.add(4); heap.add(9); heap.add(2);
        List<Integer> sorted = new ArrayList<>(List.of(5, 1, 4, 2, 3));
        DsaStructures.mergeSort(sorted, Integer::compare);
        DsaStructures.OutfitGraph graph = new DsaStructures.OutfitGraph();
        graph.connect("White shirt", "Blue jeans");
        graph.connect("White shirt", "Beige trousers");
        send(x, 200, Map.of("hashTableLookup", table.get("fit"), "bstInOrder", tree.inOrder(), "heapMaximum", heap.removeMax(), "mergeSorted", sorted,
                "binarySearchIndex", DsaStructures.binarySearch(sorted, 4), "graphNeighbours", graph.suggestions("White shirt"),
                "stack", "Used for undo/redo history", "queue", "Used for kiosk request processing"));
    }
}
