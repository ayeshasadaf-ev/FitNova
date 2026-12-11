package com.fitnova;

import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.stream.Stream;

import static com.fitnova.FitNovaServer.*;

/**
 * Brand Admin panel. Follows the "FitNova - Brand Admin Panel" use case diagram:
 * view analytics (+ customer fit feedback), manage colours and design options, manage products,
 * upload brand size charts (+ validate), manage exchange requests, manage booth locations,
 * and see the FitNova integration that the AZITA tech team sets up.
 * Every query is limited to the brand the signed-in admin belongs to.
 */
final class BrandApi {
    private BrandApi() {}

    private static void ownProduct(Connection c, long brandId, long pid) throws SQLException {
        if (Db.num(c, "SELECT COUNT(*) FROM products WHERE id=? AND brand_id=?", pid, brandId) == 0) throw new ApiException(404, "That product is not part of your brand.");
    }

    // ------------------------------------------------------- analytics report
    static void overview(HttpExchange x) throws Exception {
        method(x, "GET");
        long b = requireBrand(x).brandId();
        Map<String, Object> d = new LinkedHashMap<>();
        try (Connection c = Database.connect()) {
            d.put("brand", Db.one(c, "SELECT id,name,status FROM brands WHERE id=?", b));
            d.put("productsLive", Db.num(c, "SELECT COUNT(*) FROM products WHERE brand_id=? AND active=1", b));
            d.put("productsTotal", Db.num(c, "SELECT COUNT(*) FROM products WHERE brand_id=?", b));
            d.put("fitSuggestions", Db.num(c, "SELECT COUNT(*) FROM recommendations r JOIN products p ON p.id=r.product_id WHERE p.brand_id=?", b));
            d.put("shoppers", Db.num(c, "SELECT COUNT(DISTINCT r.user_id) FROM recommendations r JOIN products p ON p.id=r.product_id WHERE p.brand_id=?", b));
            d.put("orders", Db.num(c, "SELECT COUNT(*) FROM orders o JOIN products p ON p.id=o.product_id WHERE p.brand_id=?", b));
            d.put("revenue", Db.dbl(c, "SELECT COALESCE(SUM(o.total),0) FROM orders o JOIN products p ON p.id=o.product_id WHERE p.brand_id=?", b));
            Map<String, Object> avg = Db.one(c, "SELECT AVG(r.match_pct) a FROM recommendations r JOIN products p ON p.id=r.product_id WHERE p.brand_id=? AND r.match_pct IS NOT NULL", b);
            d.put("avgMatchPct", avg == null || avg.get("a") == null ? null : Sizing.round1(((Number) avg.get("a")).doubleValue()));
            Map<String, Long> fb = new LinkedHashMap<>();
            fb.put("TIGHT", 0L); fb.put("TRUE", 0L); fb.put("LOOSE", 0L);
            for (Map<String, Object> r : Db.rows(c, "SELECT f.fit_result k,COUNT(*) n FROM recommendation_feedback f JOIN products p ON p.id=f.product_id WHERE p.brand_id=? AND f.fit_result IS NOT NULL GROUP BY f.fit_result", b))
                fb.put((String) r.get("k"), ((Number) r.get("n")).longValue());
            d.put("fitFeedback", fb);
            d.put("sizeDistribution", Db.rows(c, "SELECT r.size_label size,COUNT(*) count FROM recommendations r JOIN products p ON p.id=r.product_id WHERE p.brand_id=? GROUP BY r.size_label ORDER BY count DESC LIMIT 6", b));
            d.put("trend", Db.rows(c, "SELECT DATE(r.created_at) day,COUNT(*) n FROM recommendations r JOIN products p ON p.id=r.product_id WHERE p.brand_id=? AND r.created_at >= NOW() - INTERVAL 30 DAY GROUP BY DATE(r.created_at) ORDER BY day", b));
            d.put("topProducts", Db.rows(c, "SELECT p.id,p.name,COUNT(r.id) suggestions,(SELECT COUNT(*) FROM orders o WHERE o.product_id=p.id) orders FROM products p LEFT JOIN recommendations r ON r.product_id=p.id WHERE p.brand_id=? GROUP BY p.id,p.name ORDER BY suggestions DESC,p.name LIMIT 5", b));
            d.put("exchangesPending", Db.num(c, "SELECT COUNT(*) FROM exchange_requests WHERE brand_id=? AND status='PENDING'", b));
            d.put("exchangesTotal", Db.num(c, "SELECT COUNT(*) FROM exchange_requests WHERE brand_id=?", b));
            d.put("boothsActive", Db.num(c, "SELECT COUNT(*) FROM booth_locations WHERE brand_id=? AND status='ACTIVE'", b));
            d.put("ticketsOpen", Db.num(c, "SELECT COUNT(*) FROM support_tickets WHERE brand_id=? AND status<>'RESOLVED'", b));
            d.put("integration", Db.one(c, "SELECT status,calls,last_call lastCall FROM brand_integrations WHERE brand_id=?", b));
        }
        send(x, 200, d);
    }

    /** "View Customer Fit Feedback": the extension of the analytics report. Customers appear by first name and initial only. */
    static void feedback(HttpExchange x) throws Exception {
        method(x, "GET");
        long b = requireBrand(x).brandId();
        String fit = param(x, "fit").toUpperCase();
        long pid = longParam(x, "productId");
        try (Connection c = Database.connect()) {
            StringBuilder sql = new StringBuilder("SELECT f.id,f.fit_result fit,f.rating,f.comment,f.created_at createdAt,p.id productId,p.name product,r.size_label size,u.full_name name FROM recommendation_feedback f JOIN products p ON p.id=f.product_id JOIN users u ON u.id=f.user_id LEFT JOIN recommendations r ON r.id=f.recommendation_id WHERE p.brand_id=?");
            List<Object> args = new ArrayList<>(List.of(b));
            if (List.of("TIGHT", "TRUE", "LOOSE").contains(fit)) { sql.append(" AND f.fit_result=?"); args.add(fit); }
            if (pid > 0) { sql.append(" AND p.id=?"); args.add(pid); }
            sql.append(" ORDER BY f.id DESC LIMIT 100");
            List<Map<String, Object>> items = Db.rows(c, sql.toString(), args.toArray());
            for (Map<String, Object> m : items) {
                String[] parts = Db.text(m.get("name")).trim().split("\\s+");
                m.put("name", parts[0] + (parts.length > 1 ? " " + parts[parts.length - 1].charAt(0) + "." : ""));
            }
            List<Map<String, Object>> summary = Db.rows(c, "SELECT p.id productId,p.name product,COUNT(f.id) total,SUM(f.fit_result='TIGHT') tight,SUM(f.fit_result='TRUE') trueToSize,SUM(f.fit_result='LOOSE') loose FROM products p JOIN recommendation_feedback f ON f.product_id=p.id WHERE p.brand_id=? AND f.fit_result IS NOT NULL GROUP BY p.id,p.name ORDER BY total DESC", b);
            send(x, 200, Map.of("items", items, "summary", summary));
        }
    }

    // ------------------------------------------------- colours & design options
    static void options(HttpExchange x) throws Exception {
        long b = requireBrand(x).brandId();
        try (Connection c = Database.connect()) {
            if (is(x, "GET")) { send(x, 200, Db.rows(c, "SELECT id,kind,name,value,active FROM brand_options WHERE brand_id=? ORDER BY kind,id", b)); return; }
            method(x, "POST");
            JsonObject j = body(x);
            String action = str(j, "action", "add");
            long id = lng(j, "id");
            if (!action.equals("add") && Db.num(c, "SELECT COUNT(*) FROM brand_options WHERE id=? AND brand_id=?", id, b) == 0) throw new ApiException(404, "That option was not found.");
            switch (action) {
                case "toggle" -> { Db.exec(c, "UPDATE brand_options SET active=? WHERE id=?", bool(j, "active"), id); send(x, 200, Map.of("message", bool(j, "active") ? "Option is now offered to shoppers." : "Option hidden from shoppers.")); }
                case "delete" -> { Db.exec(c, "DELETE FROM brand_options WHERE id=?", id); send(x, 200, Map.of("message", "Option removed.")); }
                case "add", "update" -> {
                    String kind = str(j, "kind", "COLOUR").toUpperCase(), name = str(j, "name", "").trim(), value = str(j, "value", "").trim();
                    if (name.length() < 2 || name.length() > 40) throw new IllegalArgumentException("Enter a name of 2 to 40 characters.");
                    if (kind.equals("COLOUR")) { if (!value.matches("^#[0-9a-fA-F]{6}$")) throw new IllegalArgumentException("Pick a colour so shoppers can see it."); }
                    else if (kind.equals("DESIGN")) { if (value.length() > 120) throw new IllegalArgumentException("Keep the description under 120 characters."); }
                    else throw new IllegalArgumentException("Choose colour or design option.");
                    if (action.equals("add")) {
                        if (Db.num(c, "SELECT COUNT(*) FROM brand_options WHERE brand_id=? AND kind=? AND LOWER(name)=LOWER(?)", b, kind, name) > 0) throw new IllegalArgumentException("You already have a " + kind.toLowerCase() + " called " + name + ".");
                        Db.insert(c, "INSERT INTO brand_options(brand_id,kind,name,value) VALUES(?,?,?,?)", b, kind, name, value);
                        send(x, 201, Map.of("message", name + " added."));
                    } else {
                        Db.exec(c, "UPDATE brand_options SET name=?,value=? WHERE id=?", name, value, id);
                        send(x, 200, Map.of("message", "Saved."));
                    }
                }
                default -> throw new IllegalArgumentException("Unknown action.");
            }
        }
    }

    // ----------------------------------------------------------------- products
    static void products(HttpExchange x) throws Exception {
        long b = requireBrand(x).brandId();
        if (is(x, "GET")) {
            try (Connection c = Database.connect()) {
                send(x, 200, Db.rows(c, "SELECT p.id,p.name,p.category,p.audience,p.description,p.price,p.image_url imageUrl,p.chart_version chartVersion,p.active," +
                        "(SELECT COUNT(*) FROM orders o WHERE o.product_id=p.id) orders,(SELECT COUNT(*) FROM recommendations r WHERE r.product_id=p.id) suggestions FROM products p WHERE p.brand_id=? ORDER BY p.name", b));
            }
            return;
        }
        method(x, "POST");
        JsonObject j = body(x);
        Fields f = fields(j);
        List<Sizing.Row> chart = Sizing.parseRows(str(j, "chart", ""));
        Sizing.validate(chart);
        try (Connection c = Database.connect()) {
            c.setAutoCommit(false);
            try {
                long pid = Db.insert(c, "INSERT INTO products(brand_id,name,category,audience,description,price,image_url) VALUES(?,?,?,?,?,?,?)", b, f.name, f.cat, f.aud, f.desc.isEmpty() ? null : f.desc, f.price, f.img.isEmpty() ? "/images/fallback.svg" : f.img);
                insertChart(c, pid, 1, chart);
                c.commit(); c.setAutoCommit(true);
                send(x, 201, Map.of("id", pid, "message", f.name + " added with size chart version 1."));
            } catch (Exception e) { c.rollback(); throw e; }
        }
    }

    private record Fields(String name, String cat, String aud, String desc, String img, double price) {}

    private static Fields fields(JsonObject j) {
        String name = str(j, "name", "").trim(), cat = str(j, "category", "Tops"), aud = str(j, "audience", "Women"), desc = str(j, "description", "").trim(), img = str(j, "imageUrl", "").trim();
        double price = num(j, "price");
        if (name.length() < 3) throw new IllegalArgumentException("Enter a product name.");
        if (!List.of("Tops", "Bottoms", "Dresses", "Outerwear").contains(cat)) throw new IllegalArgumentException("Choose a category.");
        if (!List.of("Women", "Men").contains(aud)) throw new IllegalArgumentException("Choose who the product is for.");
        if (price <= 0) throw new IllegalArgumentException("Enter a price greater than zero.");
        if (!img.isEmpty() && !(img.startsWith("/images/") || img.startsWith("https://") || img.startsWith("http://"))) throw new IllegalArgumentException("The image must be a bundled illustration or an http(s) link.");
        return new Fields(name, cat, aud, desc, img, price);
    }

    static void updateProduct(HttpExchange x) throws Exception {
        method(x, "POST");
        long b = requireBrand(x).brandId();
        JsonObject j = body(x);
        long pid = lng(j, "id");
        Fields f = fields(j);
        try (Connection c = Database.connect()) {
            ownProduct(c, b, pid);
            Db.exec(c, "UPDATE products SET name=?,category=?,audience=?,description=?,price=?,image_url=COALESCE(NULLIF(?,''),image_url) WHERE id=?", f.name, f.cat, f.aud, f.desc.isEmpty() ? null : f.desc, f.price, f.img, pid);
        }
        send(x, 200, Map.of("message", "Product saved."));
    }

    static void toggleProduct(HttpExchange x) throws Exception {
        method(x, "POST");
        long b = requireBrand(x).brandId();
        JsonObject j = body(x);
        try (Connection c = Database.connect()) {
            ownProduct(c, b, lng(j, "id"));
            Db.exec(c, "UPDATE products SET active=? WHERE id=?", bool(j, "active"), lng(j, "id"));
        }
        send(x, 200, Map.of("message", bool(j, "active") ? "Product is now visible in the shop." : "Product hidden from the shop."));
    }

    static void deleteProduct(HttpExchange x) throws Exception {
        method(x, "POST");
        long b = requireBrand(x).brandId();
        long pid = lng(body(x), "id");
        try (Connection c = Database.connect()) {
            ownProduct(c, b, pid);
            if (Db.num(c, "SELECT COUNT(*) FROM orders WHERE product_id=?", pid) > 0) throw new IllegalArgumentException("This product has orders, so it cannot be deleted. Hide it instead.");
            Db.exec(c, "DELETE FROM products WHERE id=?", pid);
        }
        send(x, 200, Map.of("message", "Product deleted."));
    }

    static void images(HttpExchange x) throws Exception {
        method(x, "GET");
        requireBrand(x);
        List<String> out = new ArrayList<>();
        Path dir = WEB.resolve("images").resolve("products");
        if (Files.isDirectory(dir)) {
            try (Stream<Path> s = Files.list(dir)) {
                s.map(p -> p.getFileName().toString()).filter(n -> n.matches(".*\\.(svg|png|jpg|jpeg|webp)$")).sorted().forEach(n -> out.add("/images/products/" + n));
            }
        }
        send(x, 200, out);
    }

    // -------------------------------------------------------------- size charts
    private static void insertChart(Connection c, long pid, int version, List<Sizing.Row> rows) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("INSERT INTO size_chart(product_id,size_label,bust_cm,waist_cm,hips_cm,version) VALUES(?,?,?,?,?,?)")) {
            for (Sizing.Row r : rows) {
                p.setLong(1, pid); p.setString(2, r.label()); p.setDouble(3, r.bust()); p.setDouble(4, r.waist()); p.setDouble(5, r.hips()); p.setInt(6, version);
                p.addBatch();
            }
            p.executeBatch();
        }
    }

    /** GET: every version of one product's chart. POST: validate the text and publish it as the next version. */
    static void sizeChart(HttpExchange x) throws Exception {
        long b = requireBrand(x).brandId();
        if (is(x, "GET")) {
            long pid = longParam(x, "productId");
            try (Connection c = Database.connect()) {
                ownProduct(c, b, pid);
                int current = (int) Db.num(c, "SELECT chart_version FROM products WHERE id=?", pid);
                Map<Integer, List<Map<String, Object>>> versions = new TreeMap<>(Comparator.reverseOrder());
                for (Map<String, Object> r : Db.rows(c, "SELECT version,size_label size,bust_cm bust,waist_cm waist,hips_cm hips FROM size_chart WHERE product_id=? ORDER BY version,bust_cm,id", pid))
                    versions.computeIfAbsent(((Number) r.get("version")).intValue(), k -> new ArrayList<>()).add(Map.of("size", r.get("size"), "bust", r.get("bust"), "waist", r.get("waist"), "hips", r.get("hips")));
                List<Map<String, Object>> list = new ArrayList<>();
                for (Map.Entry<Integer, List<Map<String, Object>>> e : versions.entrySet()) list.add(Map.of("version", e.getKey(), "current", e.getKey() == current, "rows", e.getValue()));
                send(x, 200, Map.of("productId", pid, "currentVersion", current, "versions", list));
            }
            return;
        }
        method(x, "POST");
        JsonObject j = body(x);
        long pid = lng(j, "productId");
        List<Sizing.Row> rows = Sizing.parseRows(str(j, "chart", ""));
        Sizing.validate(rows);
        try (Connection c = Database.connect()) {
            ownProduct(c, b, pid);
            c.setAutoCommit(false);
            try {
                int next = (int) Db.num(c, "SELECT COALESCE(MAX(version),0)+1 FROM size_chart WHERE product_id=?", pid);
                insertChart(c, pid, next, rows);
                Db.exec(c, "UPDATE products SET chart_version=? WHERE id=?", next, pid);
                c.commit(); c.setAutoCommit(true);
                send(x, 200, Map.of("version", next, "message", "Chart validated and published as version " + next + ". Earlier versions are kept for rollback."));
            } catch (Exception e) { c.rollback(); throw e; }
        }
    }

    /** "Validate Size Chart Data": the check that runs on every upload. Dry run, nothing is saved. */
    static void validateChart(HttpExchange x) throws Exception {
        method(x, "POST");
        requireBrand(x);
        List<Sizing.Row> rows = Sizing.parseRows(str(body(x), "chart", ""));
        Sizing.validate(rows);
        List<Map<String, Object>> preview = new ArrayList<>();
        for (Sizing.Row r : rows) preview.add(Map.of("size", r.label(), "bust", r.bust(), "waist", r.waist(), "hips", r.hips()));
        send(x, 200, Map.of("valid", true, "sizes", rows.size(), "rows", preview, "message", "Chart is valid: " + rows.size() + " sizes, no gaps, overlaps or duplicates."));
    }

    static void rollback(HttpExchange x) throws Exception {
        method(x, "POST");
        long b = requireBrand(x).brandId();
        JsonObject j = body(x);
        long pid = lng(j, "productId");
        int version = (int) lng(j, "version");
        try (Connection c = Database.connect()) {
            ownProduct(c, b, pid);
            if (Db.num(c, "SELECT COUNT(*) FROM size_chart WHERE product_id=? AND version=?", pid, version) == 0) throw new IllegalArgumentException("That chart version does not exist.");
            Db.exec(c, "UPDATE products SET chart_version=? WHERE id=?", version, pid);
        }
        send(x, 200, Map.of("message", "Version " + version + " is live again."));
    }

    // ---------------------------------------------------------------- exchanges
    static void exchanges(HttpExchange x) throws Exception {
        method(x, "GET");
        long b = requireBrand(x).brandId();
        String status = param(x, "status").toUpperCase();
        try (Connection c = Database.connect()) {
            StringBuilder sql = new StringBuilder("SELECT e.id,e.order_id orderId,e.current_size currentSize,e.requested_size requestedSize,e.reason,e.status,e.brand_note note,e.created_at createdAt,e.updated_at updatedAt,p.name product,u.full_name customer,o.quantity,o.created_at orderedAt FROM exchange_requests e JOIN products p ON p.id=e.product_id JOIN users u ON u.id=e.user_id JOIN orders o ON o.id=e.order_id WHERE e.brand_id=?");
            List<Object> args = new ArrayList<>(List.of(b));
            if (List.of("PENDING", "APPROVED", "REJECTED", "COMPLETED").contains(status)) { sql.append(" AND e.status=?"); args.add(status); }
            sql.append(" ORDER BY FIELD(e.status,'PENDING','APPROVED','COMPLETED','REJECTED'),e.id DESC LIMIT 200");
            List<Map<String, Object>> items = Db.rows(c, sql.toString(), args.toArray());
            for (Map<String, Object> m : items) {
                String[] parts = Db.text(m.get("customer")).trim().split("\\s+");
                m.put("customer", parts[0] + (parts.length > 1 ? " " + parts[parts.length - 1].charAt(0) + "." : ""));
            }
            Map<String, Object> counts = new LinkedHashMap<>();
            for (String s : List.of("PENDING", "APPROVED", "COMPLETED", "REJECTED")) counts.put(s, Db.num(c, "SELECT COUNT(*) FROM exchange_requests WHERE brand_id=? AND status=?", b, s));
            send(x, 200, Map.of("items", items, "counts", counts));
        }
    }

    /** PENDING -> APPROVED or REJECTED; APPROVED -> COMPLETED (the order's size is updated to the new size). */
    static void decideExchange(HttpExchange x) throws Exception {
        method(x, "POST");
        FitNovaServer.Auth a = requireBrand(x);
        JsonObject j = body(x);
        long id = lng(j, "id");
        String decision = str(j, "decision", "").toUpperCase(), note = str(j, "note", "").trim();
        if (note.length() > 300) note = note.substring(0, 300);
        try (Connection c = Database.connect()) {
            Map<String, Object> e = Db.one(c, "SELECT status,order_id,requested_size FROM exchange_requests WHERE id=? AND brand_id=?", id, a.brandId());
            if (e == null) throw new ApiException(404, "That exchange request was not found.");
            String cur = (String) e.get("status");
            boolean ok = (cur.equals("PENDING") && (decision.equals("APPROVED") || decision.equals("REJECTED"))) || (cur.equals("APPROVED") && decision.equals("COMPLETED"));
            if (!ok) throw new IllegalArgumentException("A " + cur.toLowerCase() + " request cannot be marked " + decision.toLowerCase() + ".");
            if (decision.equals("REJECTED") && note.isEmpty()) throw new IllegalArgumentException("Add a short note so the shopper knows why.");
            c.setAutoCommit(false);
            try {
                Db.exec(c, "UPDATE exchange_requests SET status=?,brand_note=COALESCE(NULLIF(?,''),brand_note) WHERE id=?", decision, note, id);
                if (decision.equals("COMPLETED")) Db.exec(c, "UPDATE orders SET size_label=? WHERE id=?", e.get("requested_size"), e.get("order_id"));
                c.commit(); c.setAutoCommit(true);
            } catch (Exception ex) { c.rollback(); throw ex; }
        }
        send(x, 200, Map.of("message", "Request marked " + decision.toLowerCase() + "."));
    }

    // ------------------------------------------------------------------- booths
    static void booths(HttpExchange x) throws Exception {
        long b = requireBrand(x).brandId();
        try (Connection c = Database.connect()) {
            if (is(x, "GET")) {
                Map<String, Object> contract = activeContract(c, b);
                send(x, 200, Map.of(
                    "booths", Db.rows(c, "SELECT l.id,l.name,l.city,l.address,l.booth_code code,l.status,(SELECT COUNT(*) FROM support_tickets t WHERE t.booth_id=l.id AND t.status<>'RESOLVED') openTickets FROM booth_locations l WHERE l.brand_id=? ORDER BY l.city,l.name", b),
                    "tickets", Db.rows(c, "SELECT t.id,t.subject,t.description,t.priority,t.status,t.resolution,t.created_at createdAt,l.name booth FROM support_tickets t LEFT JOIN booth_locations l ON l.id=t.booth_id WHERE t.brand_id=? ORDER BY t.id DESC LIMIT 30", b),
                    "limit", contract == null ? 0 : contract.get("booth_limit"), "plan", contract == null ? "" : contract.get("plan")));
                return;
            }
            method(x, "POST");
            JsonObject j = body(x);
            String action = str(j, "action", "add");
            long id = lng(j, "id");
            if (!action.equals("add") && Db.num(c, "SELECT COUNT(*) FROM booth_locations WHERE id=? AND brand_id=?", id, b) == 0) throw new ApiException(404, "That booth was not found.");
            switch (action) {
                case "add" -> {
                    String name = str(j, "name", "").trim(), city = str(j, "city", "").trim(), address = str(j, "address", "").trim();
                    if (name.length() < 3 || city.length() < 2) throw new IllegalArgumentException("Enter a booth name and a city.");
                    Map<String, Object> contract = activeContract(c, b);
                    if (contract == null) throw new IllegalArgumentException("Your brand has no active contract. Ask AZITA to renew it before adding booths.");
                    long used = Db.num(c, "SELECT COUNT(*) FROM booth_locations WHERE brand_id=?", b);
                    if (used >= ((Number) contract.get("booth_limit")).longValue()) throw new IllegalArgumentException("Your " + contract.get("plan") + " plan includes " + contract.get("booth_limit") + " booth(s). Ask AZITA to upgrade the plan for more.");
                    String prefix = "FNB-" + (city.replaceAll("[^A-Za-z]", "") + "XXX").substring(0, 3).toUpperCase() + "-";
                    String code; int n = 1;
                    do { code = prefix + String.format("%02d", n++); } while (Db.num(c, "SELECT COUNT(*) FROM booth_locations WHERE booth_code=?", code) > 0);
                    Db.insert(c, "INSERT INTO booth_locations(brand_id,name,city,address,booth_code) VALUES(?,?,?,?,?)", b, name, city, address, code);
                    send(x, 201, Map.of("message", name + " added as " + code + ".", "code", code));
                }
                case "update" -> {
                    String name = str(j, "name", "").trim(), city = str(j, "city", "").trim(), address = str(j, "address", "").trim();
                    if (name.length() < 3 || city.length() < 2) throw new IllegalArgumentException("Enter a booth name and a city.");
                    Db.exec(c, "UPDATE booth_locations SET name=?,city=?,address=? WHERE id=?", name, city, address, id);
                    send(x, 200, Map.of("message", "Booth saved."));
                }
                case "status" -> {
                    String st = str(j, "status", "");
                    if (!List.of("ACTIVE", "INACTIVE").contains(st)) throw new IllegalArgumentException("Choose active or inactive. Maintenance is set by the AZITA tech team.");
                    if (Db.text(Db.one(c, "SELECT status FROM booth_locations WHERE id=?", id).get("status")).equals("MAINTENANCE")) throw new IllegalArgumentException("This booth is in maintenance. The AZITA tech team will reopen it.");
                    Db.exec(c, "UPDATE booth_locations SET status=? WHERE id=?", st, id);
                    send(x, 200, Map.of("message", "Booth is now " + st.toLowerCase() + "."));
                }
                case "delete" -> { Db.exec(c, "DELETE FROM booth_locations WHERE id=?", id); send(x, 200, Map.of("message", "Booth removed.")); }
                default -> throw new IllegalArgumentException("Unknown action.");
            }
        }
    }

    static Map<String, Object> activeContract(Connection c, long brandId) throws SQLException {
        return Db.one(c, "SELECT plan,booth_limit,monthly_fee,start_date,end_date FROM brand_contracts WHERE brand_id=? AND status='ACTIVE' AND end_date >= CURDATE() ORDER BY end_date DESC LIMIT 1", brandId);
    }

    /** A brand admin reports a booth problem. The AZITA tech team handles it ("Handle Booth Technical Support"). */
    static void reportIssue(HttpExchange x) throws Exception {
        method(x, "POST");
        FitNovaServer.Auth a = requireBrand(x);
        JsonObject j = body(x);
        String subject = str(j, "subject", "").trim(), desc = str(j, "description", "").trim(), pr = str(j, "priority", "NORMAL").toUpperCase();
        long booth = lng(j, "boothId");
        if (subject.length() < 4) throw new IllegalArgumentException("Give the problem a short title.");
        if (!List.of("LOW", "NORMAL", "HIGH").contains(pr)) pr = "NORMAL";
        try (Connection c = Database.connect()) {
            if (booth > 0 && Db.num(c, "SELECT COUNT(*) FROM booth_locations WHERE id=? AND brand_id=?", booth, a.brandId()) == 0) throw new ApiException(404, "That booth was not found.");
            Db.insert(c, "INSERT INTO support_tickets(brand_id,booth_id,subject,description,priority,raised_by) VALUES(?,?,?,?,?,?)", a.brandId(), booth > 0 ? booth : null, subject, desc.length() > 600 ? desc.substring(0, 600) : desc, pr, a.id());
        }
        send(x, 201, Map.of("message", "Sent to the AZITA tech team."));
    }

    // -------------------------------------------------------------- integration
    /** Read-only for brands: the AZITA tech team connects FitNova to the brand's website or app. */
    static void integration(HttpExchange x) throws Exception {
        method(x, "GET");
        long b = requireBrand(x).brandId();
        try (Connection c = Database.connect()) {
            Map<String, Object> row = Db.one(c, "SELECT platform,site_url siteUrl,api_key apiKey,status,calls,last_call lastCall,last_check lastCheck,check_note checkNote FROM brand_integrations WHERE brand_id=?", b);
            send(x, 200, row == null ? Map.of("status", "NOT_CONNECTED") : row);
        }
    }

    // ------------------------------------------------------- brand profile / plan
    /** The brand's own details and subscription. Brand admins collaborate on onboarding by keeping their details current. */
    static void profile(HttpExchange x) throws Exception {
        long b = requireBrand(x).brandId();
        try (Connection c = Database.connect()) {
            if (is(x, "POST")) {
                JsonObject j = body(x);
                String desc = str(j, "description", "").trim(), email = str(j, "contactEmail", "").trim(), site = str(j, "website", "").trim();
                if (!email.isEmpty() && !email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) throw new IllegalArgumentException("Enter a valid contact email.");
                if (!site.isEmpty() && !site.matches("^https?://.+")) throw new IllegalArgumentException("The website must start with http:// or https://");
                Db.exec(c, "UPDATE brands SET description=?,contact_email=?,website=? WHERE id=?", desc.length() > 500 ? desc.substring(0, 500) : desc, email.isEmpty() ? null : email, site.isEmpty() ? null : site, b);
                send(x, 200, Map.of("message", "Brand details saved."));
                return;
            }
            method(x, "GET");
            send(x, 200, Map.of(
                "brand", Db.one(c, "SELECT id,name,description,status,contact_email contactEmail,website FROM brands WHERE id=?", b),
                "contracts", Db.rows(c, "SELECT id,plan,monthly_fee fee,booth_limit boothLimit,start_date startDate,end_date endDate,status,notes FROM brand_contracts WHERE brand_id=? ORDER BY end_date DESC", b)));
        }
    }
}
