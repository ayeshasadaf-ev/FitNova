package com.fitnova;

import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;
import java.sql.*;
import java.util.*;

import static com.fitnova.FitNovaServer.*;

/** Product pages, brand-wise sizes, demo orders and remote gifting. */
final class ShopApi {
    private ShopApi() {}

    static Map<String, Object> productRow(ResultSet r) throws SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.getLong("id")); m.put("name", r.getString("name")); m.put("category", r.getString("category")); m.put("audience", r.getString("audience"));
        m.put("description", r.getString("description")); m.put("price", r.getBigDecimal("price")); m.put("imageUrl", r.getString("image_url"));
        m.put("brand", r.getString("brand")); m.put("brandId", r.getLong("brand_id"));
        return m;
    }

    /** Real photos the owner dropped into web/images/photos (file name = product name as a slug). */
    static void photos(HttpExchange x) throws Exception {
        method(x, "GET");
        Map<String, String> out = new LinkedHashMap<>();
        java.nio.file.Path dir = WEB.resolve("images").resolve("photos");
        if (java.nio.file.Files.isDirectory(dir)) {
            try (java.util.stream.Stream<java.nio.file.Path> st = java.nio.file.Files.list(dir)) {
                st.map(f -> f.getFileName().toString()).filter(n -> n.matches("(?i).*\\.(jpg|jpeg|png|webp|avif)$")).sorted()
                  .forEach(n -> out.put(n.substring(0, n.lastIndexOf('.')).toLowerCase(Locale.ROOT), "/images/photos/" + n));
            }
        }
        send(x, 200, out);
    }

    static void brands(HttpExchange x) throws Exception {
        method(x, "GET");
        List<Map<String, Object>> out = new ArrayList<>();
        try (Connection c = Database.connect(); Statement s = c.createStatement(); ResultSet r = s.executeQuery("SELECT id,name,description FROM brands ORDER BY name")) {
            while (r.next()) out.add(Map.of("id", r.getLong(1), "name", r.getString(2), "description", String.valueOf(r.getString(3))));
        }
        send(x, 200, out);
    }

    static void productDetail(HttpExchange x) throws Exception {
        method(x, "GET");
        long id = longParam(x, "id");
        try (Connection c = Database.connect(); PreparedStatement p = c.prepareStatement(
                "SELECT p.id,p.name,p.category,p.audience,p.description,p.price,p.image_url,b.name brand,b.id brand_id,p.chart_version FROM products p JOIN brands b ON b.id=p.brand_id WHERE p.id=? AND p.active=1 AND b.status='ACTIVE'")) {
            p.setLong(1, id);
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()) throw new ApiException(404, "That product is not available.");
                Map<String, Object> m = productRow(r);
                m.put("chartVersion", r.getInt("chart_version"));
                List<Map<String, Object>> sizes = new ArrayList<>();
                for (Sizing.Row row : Sizing.chart(c, id)) sizes.add(Map.of("size", row.label(), "bust", row.bust(), "waist", row.waist(), "hips", row.hips()));
                m.put("sizes", sizes);
                List<Map<String, Object>> colours = new ArrayList<>(), designs = new ArrayList<>();
                try (PreparedStatement o = c.prepareStatement("SELECT kind,name,value FROM brand_options WHERE brand_id=? AND active=1 ORDER BY id")) {
                    o.setLong(1, r.getLong("brand_id"));
                    try (ResultSet or = o.executeQuery()) {
                        while (or.next()) (or.getString(1).equals("COLOUR") ? colours : designs).add(Map.of("name", or.getString(2), "value", String.valueOf(or.getString(3))));
                    }
                }
                m.put("colours", colours); m.put("designOptions", designs);
                send(x, 200, m);
            }
        }
    }

    /** Recommended size in every brand: one product per brand (same audience, same category when possible). */
    static List<Map<String, Object>> brandSizes(Connection c, String audience, String category, double bust, double waist, double hips, boolean loose) throws SQLException {
        Map<Long, long[]> pick = new LinkedHashMap<>();   // brandId -> {productId, sameCategory?1:0}
        Map<Long, String[]> names = new HashMap<>();
        try (PreparedStatement p = c.prepareStatement("SELECT p.id,p.name,p.category,b.id,b.name FROM products p JOIN brands b ON b.id=p.brand_id WHERE p.active=1 AND b.status='ACTIVE' AND p.audience=? ORDER BY p.id")) {
            p.setString(1, audience);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    long bid = r.getLong(4); boolean same = r.getString(3).equals(category);
                    long[] cur = pick.get(bid);
                    if (cur == null || (same && cur[1] == 0)) { pick.put(bid, new long[]{r.getLong(1), same ? 1 : 0}); names.put(bid, new String[]{r.getString(5), r.getString(2)}); }
                }
            }
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map.Entry<Long, long[]> e : pick.entrySet()) {
            List<Sizing.Row> chart = Sizing.chart(c, e.getValue()[0]);
            if (chart.isEmpty()) continue;
            Map<String, Object> rec = Sizing.recommend(chart, bust, waist, hips, loose);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("brand", names.get(e.getKey())[0]); m.put("product", names.get(e.getKey())[1]); m.put("productId", e.getValue()[0]);
            m.put("size", rec.get("size")); m.put("range", rec.get("range")); m.put("matchPct", rec.get("matchPct"));
            out.add(m);
        }
        return out;
    }

    // ------------------------------------------------------------------- orders
    static void orders(HttpExchange x) throws Exception {
        long uid = userId(x);
        if (is(x, "GET")) {
            List<Map<String, Object>> out = new ArrayList<>();
            try (Connection c = Database.connect(); PreparedStatement p = c.prepareStatement(
                    "SELECT o.id,o.size_label,o.quantity,o.total,o.payment_method,o.status,o.ship_name,o.ship_city,o.gift_id,o.created_at,p.name product,p.image_url,o.product_id," +
                    "(SELECT e.status FROM exchange_requests e WHERE e.order_id=o.id ORDER BY e.id DESC LIMIT 1) ex_status,(SELECT e.brand_note FROM exchange_requests e WHERE e.order_id=o.id ORDER BY e.id DESC LIMIT 1) ex_note," +
                    "(SELECT e.requested_size FROM exchange_requests e WHERE e.order_id=o.id ORDER BY e.id DESC LIMIT 1) ex_size FROM orders o JOIN products p ON p.id=o.product_id WHERE o.user_id=? ORDER BY o.id DESC")) {
                p.setLong(1, uid);
                try (ResultSet r = p.executeQuery()) {
                    while (r.next()) {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("id", r.getLong("id")); m.put("product", r.getString("product")); m.put("imageUrl", r.getString("image_url")); m.put("size", r.getString("size_label"));
                        m.put("quantity", r.getInt("quantity")); m.put("total", r.getBigDecimal("total")); m.put("payment", r.getString("payment_method")); m.put("status", r.getString("status"));
                        m.put("shipTo", r.getString("ship_name") + (r.getString("ship_city") == null ? "" : ", " + r.getString("ship_city")));
                        m.put("isGift", r.getObject("gift_id") != null); m.put("createdAt", ts(r, "created_at")); m.put("productId", r.getLong("product_id"));
                        m.put("exchangeStatus", r.getString("ex_status")); m.put("exchangeNote", r.getString("ex_note")); m.put("exchangeSize", r.getString("ex_size"));
                        out.add(m);
                    }
                }
            }
            send(x, 200, out);
            return;
        }
        method(x, "POST");
        try (Connection m = Database.connect()) { if (Platform.bool(m, "maintenance_mode")) throw new ApiException(503, "Ordering is paused for a short while. Please try again later."); }
        JsonObject j = body(x);
        long pid = lng(j, "productId");
        int qty = (int) num(j, "quantity");
        String size = str(j, "size", "").trim(), name = str(j, "name", "").trim(), address = str(j, "address", "").trim(), city = str(j, "city", "").trim(), phone = str(j, "phone", "").trim();
        String pay = str(j, "payment", "COD");
        if (qty < 1 || qty > 10) throw new IllegalArgumentException("Choose a quantity from 1 to 10.");
        if (name.isEmpty() || address.length() < 6) throw new IllegalArgumentException("Enter the delivery name and address.");
        if (!List.of("COD", "CARD_DEMO").contains(pay)) throw new IllegalArgumentException("Choose a payment method.");
        try (Connection c = Database.connect()) {
            java.math.BigDecimal price = null;
            try (PreparedStatement p = c.prepareStatement("SELECT p.price FROM products p JOIN brands b ON b.id=p.brand_id WHERE p.id=? AND p.active=1 AND b.status='ACTIVE'")) {
                p.setLong(1, pid);
                try (ResultSet r = p.executeQuery()) { if (r.next()) price = r.getBigDecimal(1); }
            }
            if (price == null) throw new IllegalArgumentException("That product is not available.");
            boolean sizeOk = false;
            for (Sizing.Row row : Sizing.chart(c, pid)) if (row.label().equals(size)) sizeOk = true;
            if (!sizeOk) throw new IllegalArgumentException("Choose a size from the size chart.");
            long giftId = lng(j, "giftId");
            if (giftId > 0) {
                try (PreparedStatement p = c.prepareStatement("SELECT 1 FROM gift_requests WHERE id=? AND buyer_id=?")) {
                    p.setLong(1, giftId); p.setLong(2, uid);
                    try (ResultSet r = p.executeQuery()) { if (!r.next()) throw new IllegalArgumentException("That gift request was not found."); }
                }
            }
            try (PreparedStatement p = c.prepareStatement("INSERT INTO orders(user_id,product_id,size_label,quantity,unit_price,total,payment_method,ship_name,ship_phone,ship_address,ship_city,gift_id) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
                p.setLong(1, uid); p.setLong(2, pid); p.setString(3, size); p.setInt(4, qty); p.setBigDecimal(5, price); p.setBigDecimal(6, price.multiply(java.math.BigDecimal.valueOf(qty)));
                p.setString(7, pay); p.setString(8, name); p.setString(9, phone); p.setString(10, address); p.setString(11, city);
                if (giftId > 0) p.setLong(12, giftId); else p.setNull(12, Types.BIGINT);
                p.executeUpdate();
                try (ResultSet r = p.getGeneratedKeys()) { r.next(); send(x, 201, Map.of("orderId", r.getLong(1), "total", price.multiply(java.math.BigDecimal.valueOf(qty)), "message", "Order placed. This is a demo: no payment was taken.")); }
            }
        }
    }

    // -------------------------------------------------------------------- gifts

    static void gifts(HttpExchange x) throws Exception {
        long uid = userId(x);
        if (is(x, "GET")) {
            List<Map<String, Object>> out = new ArrayList<>();
            try (Connection c = Database.connect(); PreparedStatement p = c.prepareStatement(
                    "SELECT g.id,g.token,g.recipient_name,g.status,g.recipient_size,g.expires_at,g.created_at,g.product_id,p.name product,p.image_url FROM gift_requests g JOIN products p ON p.id=g.product_id WHERE g.buyer_id=? ORDER BY g.id DESC")) {
                p.setLong(1, uid);
                try (ResultSet r = p.executeQuery()) {
                    while (r.next()) {
                        Timestamp exp = r.getTimestamp("expires_at");
                        String status = r.getString("status");
                        boolean expired = status.equals("PENDING") && exp.getTime() < System.currentTimeMillis();
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("id", r.getLong("id")); m.put("token", r.getString("token")); m.put("recipient", r.getString("recipient_name"));
                        m.put("status", expired ? "EXPIRED" : status); m.put("size", r.getString("recipient_size")); m.put("productId", r.getLong("product_id"));
                        m.put("product", r.getString("product")); m.put("imageUrl", r.getString("image_url")); m.put("expiresAt", exp.toInstant().toString());
                        m.put("createdAt", ts(r, "created_at"));
                        out.add(m);
                    }
                }
            }
            send(x, 200, out);
            return;
        }
        method(x, "POST");
        JsonObject j = body(x);
        long pid = lng(j, "productId");
        String recipient = str(j, "recipientName", "").trim();
        final long GIFT_HOURS;
        try (Connection m = Database.connect()) {
            if (Platform.bool(m, "maintenance_mode")) throw new ApiException(503, "Gifting is paused for a short while. Please try again later.");
            GIFT_HOURS = Platform.integer(m, "gift_link_hours");
        }
        if (recipient.isEmpty()) throw new IllegalArgumentException("Enter the name of the person you are gifting to.");
        try (Connection c = Database.connect()) {
            try (PreparedStatement p = c.prepareStatement("SELECT 1 FROM products WHERE id=? AND active=1")) {
                p.setLong(1, pid);
                try (ResultSet r = p.executeQuery()) { if (!r.next()) throw new IllegalArgumentException("That product is not available."); }
            }
            String tok = token().substring(0, 32);
            Timestamp exp = new Timestamp(System.currentTimeMillis() + GIFT_HOURS * 3600_000L);
            try (PreparedStatement p = c.prepareStatement("INSERT INTO gift_requests(token,buyer_id,product_id,recipient_name,expires_at) VALUES(?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
                p.setString(1, tok); p.setLong(2, uid); p.setLong(3, pid); p.setString(4, recipient); p.setTimestamp(5, exp);
                p.executeUpdate();
                try (ResultSet r = p.getGeneratedKeys()) {
                    r.next();
                    send(x, 201, Map.of("id", r.getLong(1), "token", tok, "path", "/gift.html?t=" + tok, "expiresAt", exp.toInstant().toString(), "hours", GIFT_HOURS));
                }
            }
        }
    }

    /** The buyer picks a size from the chart themselves when the recipient will not share. */
    static void giftManual(HttpExchange x) throws Exception {
        method(x, "POST");
        long uid = userId(x);
        JsonObject j = body(x);
        long id = lng(j, "giftId");
        String size = str(j, "size", "").trim();
        try (Connection c = Database.connect()) {
            long pid = 0;
            try (PreparedStatement p = c.prepareStatement("SELECT product_id FROM gift_requests WHERE id=? AND buyer_id=?")) {
                p.setLong(1, id); p.setLong(2, uid);
                try (ResultSet r = p.executeQuery()) { if (r.next()) pid = r.getLong(1); }
            }
            if (pid == 0) throw new ApiException(404, "That gift request was not found.");
            boolean ok = false;
            for (Sizing.Row row : Sizing.chart(c, pid)) if (row.label().equals(size)) ok = true;
            if (!ok) throw new IllegalArgumentException("Choose a size from the size chart.");
            try (PreparedStatement p = c.prepareStatement("UPDATE gift_requests SET status='MANUAL',recipient_size=? WHERE id=? AND buyer_id=?")) {
                p.setString(1, size); p.setLong(2, id); p.setLong(3, uid); p.executeUpdate();
            }
            send(x, 200, Map.of("message", "Size " + size + " saved for this gift."));
        }
    }

    /** Public: what the recipient sees when they open the link. */
    static void giftPublic(HttpExchange x) throws Exception {
        method(x, "GET");
        try (Connection c = Database.connect(); PreparedStatement p = c.prepareStatement(
                "SELECT g.recipient_name,g.status,g.expires_at,p.name product,p.image_url,b.name brand,u.full_name buyer FROM gift_requests g JOIN products p ON p.id=g.product_id JOIN brands b ON b.id=p.brand_id JOIN users u ON u.id=g.buyer_id WHERE g.token=?")) {
            p.setString(1, param(x, "token"));
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()) throw new ApiException(404, "This gift link is not valid.");
                boolean expired = r.getTimestamp("expires_at").getTime() < System.currentTimeMillis();
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("recipient", r.getString("recipient_name")); m.put("product", r.getString("product")); m.put("imageUrl", r.getString("image_url"));
                m.put("brand", r.getString("brand")); m.put("buyer", r.getString("buyer").split(" ")[0]);
                m.put("status", r.getString("status")); m.put("expired", expired);
                send(x, 200, m);
            }
        }
    }

    /**
     * Public: the recipient types their measurements. Only the resulting size is stored; the
     * measurements themselves are used once and discarded, so the buyer never sees them.
     */
    static void giftRespond(HttpExchange x) throws Exception {
        method(x, "POST");
        JsonObject j = body(x);
        double bust = num(j, "bustCm"), waist = num(j, "waistCm"), hips = num(j, "hipsCm");
        if (bust < 40 || waist < 40 || hips < 40 || bust > 200 || waist > 200 || hips > 200) throw new IllegalArgumentException("Enter bust, waist and hips in centimetres.");
        try (Connection c = Database.connect()) {
            long id = 0, pid = 0;
            try (PreparedStatement p = c.prepareStatement("SELECT id,product_id,status,expires_at FROM gift_requests WHERE token=?")) {
                p.setString(1, str(j, "token", ""));
                try (ResultSet r = p.executeQuery()) {
                    if (!r.next()) throw new ApiException(404, "This gift link is not valid.");
                    if (r.getTimestamp("expires_at").getTime() < System.currentTimeMillis()) throw new ApiException(410, "This gift link has expired. Ask the sender for a new one.");
                    if (!r.getString("status").equals("PENDING")) throw new ApiException(409, "This gift link was already used.");
                    id = r.getLong(1); pid = r.getLong(2);
                }
            }
            List<Sizing.Row> chart = Sizing.chart(c, pid);
            if (chart.isEmpty()) throw new IllegalArgumentException("No size chart is available for this gift yet.");
            Map<String, Object> rec = Sizing.recommend(chart, bust, waist, hips, str(j, "fitPreference", "REGULAR").equalsIgnoreCase("LOOSE"));
            try (PreparedStatement p = c.prepareStatement("UPDATE gift_requests SET status='SIZE_SHARED',recipient_size=? WHERE id=?")) {
                p.setString(1, (String) rec.get("size")); p.setLong(2, id); p.executeUpdate();
            }
            send(x, 200, Map.of("size", rec.get("size"), "message", "Thank you! Your size was shared with the sender. They never see your measurements."));
        }
    }

    // ---------------------------------------------------------------- exchanges
    /** Shoppers ask a brand to swap the size of an order. The brand admin decides in the brand panel. */
    static void exchanges(HttpExchange x) throws Exception {
        long uid = userId(x);
        if (is(x, "GET")) {
            List<Map<String, Object>> out = new ArrayList<>();
            try (Connection c = Database.connect(); PreparedStatement p = c.prepareStatement(
                    "SELECT e.id,e.order_id,e.current_size,e.requested_size,e.reason,e.status,e.brand_note,e.created_at,p.name product FROM exchange_requests e JOIN products p ON p.id=e.product_id WHERE e.user_id=? ORDER BY e.id DESC")) {
                p.setLong(1, uid);
                try (ResultSet r = p.executeQuery()) {
                    while (r.next()) {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("id", r.getLong(1)); m.put("orderId", r.getLong(2)); m.put("from", r.getString(3)); m.put("to", r.getString(4)); m.put("reason", r.getString(5));
                        m.put("status", r.getString(6)); m.put("note", r.getString(7)); m.put("createdAt", ts(r, "created_at")); m.put("product", r.getString(9));
                        out.add(m);
                    }
                }
            }
            send(x, 200, out);
            return;
        }
        method(x, "POST");
        JsonObject j = body(x);
        long orderId = lng(j, "orderId");
        String size = str(j, "size", "").trim(), reason = str(j, "reason", "").trim();
        if (reason.length() < 3) throw new IllegalArgumentException("Tell the brand briefly why you want to exchange (for example: too tight at the hips).");
        try (Connection c = Database.connect()) {
            long pid = 0, brandId = 0; String current = null; Timestamp placed = null;
            try (PreparedStatement p = c.prepareStatement("SELECT o.product_id,o.size_label,o.created_at,pr.brand_id FROM orders o JOIN products pr ON pr.id=o.product_id WHERE o.id=? AND o.user_id=?")) {
                p.setLong(1, orderId); p.setLong(2, uid);
                try (ResultSet r = p.executeQuery()) { if (r.next()) { pid = r.getLong(1); current = r.getString(2); placed = r.getTimestamp(3); brandId = r.getLong(4); } }
            }
            if (pid == 0) throw new ApiException(404, "That order was not found.");
            int windowDays = Platform.integer(c, "exchange_window_days");
            if (placed.getTime() + windowDays * 86_400_000L < System.currentTimeMillis()) throw new IllegalArgumentException("The exchange window for this order (" + windowDays + " days) has passed.");
            if (size.equals(current)) throw new IllegalArgumentException("Choose a different size from the one you ordered.");
            boolean ok = false;
            for (Sizing.Row row : Sizing.chart(c, pid)) if (row.label().equals(size)) ok = true;
            if (!ok) throw new IllegalArgumentException("Choose a size from the size chart.");
            try (PreparedStatement p = c.prepareStatement("SELECT 1 FROM exchange_requests WHERE order_id=? AND status IN ('PENDING','APPROVED')")) {
                p.setLong(1, orderId);
                try (ResultSet r = p.executeQuery()) { if (r.next()) throw new IllegalArgumentException("This order already has an open exchange request."); }
            }
            try (PreparedStatement p = c.prepareStatement("INSERT INTO exchange_requests(order_id,user_id,brand_id,product_id,current_size,requested_size,reason) VALUES(?,?,?,?,?,?,?)")) {
                p.setLong(1, orderId); p.setLong(2, uid); p.setLong(3, brandId); p.setLong(4, pid); p.setString(5, current); p.setString(6, size); p.setString(7, reason.length() > 300 ? reason.substring(0, 300) : reason);
                p.executeUpdate();
            }
            send(x, 201, Map.of("message", "Exchange requested. The brand will review it."));
        }
    }
}
