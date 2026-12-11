package com.fitnova;

import java.sql.*;
import java.util.*;

/**
 * Runs at server start. Brings an existing fitnova_db up to date (new tables, new columns, demo data)
 * so nobody has to re-run schema.sql. Every step is safe to repeat.
 */
final class Schema {
    private Schema() {}

    /** Staff accounts come only from environment variables. Nothing is hard-coded and nothing is created if a variable is empty. */
    private static String env(String k) { String v = System.getenv(k); return v == null ? "" : v.trim(); }
    static final String ADMIN_EMAIL = env("FITNOVA_BRAND_EMAIL"), ADMIN_PASSWORD = env("FITNOVA_BRAND_PASSWORD");
    static final String NORTHLINE_EMAIL = env("FITNOVA_NORTHLINE_EMAIL"), NORTHLINE_PASSWORD = env("FITNOVA_NORTHLINE_PASSWORD");
    static final String AZITA_EMAIL = env("FITNOVA_AZITA_EMAIL"), AZITA_PASSWORD = env("FITNOVA_AZITA_PASSWORD");
    static final String TECH_EMAIL = env("FITNOVA_TECH_EMAIL"), TECH_PASSWORD = env("FITNOVA_TECH_PASSWORD");

    private static final String[] TABLES = {
        "CREATE TABLE IF NOT EXISTS users (id BIGINT PRIMARY KEY AUTO_INCREMENT, full_name VARCHAR(120) NOT NULL, email VARCHAR(180) NOT NULL UNIQUE, password_hash VARCHAR(300) NOT NULL, role ENUM('SHOPPER','BRAND_ADMIN') NOT NULL DEFAULT 'SHOPPER', created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)",
        "CREATE TABLE IF NOT EXISTS brands (id BIGINT PRIMARY KEY AUTO_INCREMENT, name VARCHAR(120) NOT NULL, description VARCHAR(500), created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)",
        "CREATE TABLE IF NOT EXISTS products (id BIGINT PRIMARY KEY AUTO_INCREMENT, brand_id BIGINT NOT NULL, name VARCHAR(180) NOT NULL, category VARCHAR(80) NOT NULL, description TEXT, price DECIMAL(10,2) NOT NULL DEFAULT 0, image_url VARCHAR(700), active BOOLEAN NOT NULL DEFAULT TRUE, created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, CONSTRAINT fk_product_brand FOREIGN KEY (brand_id) REFERENCES brands(id))",
        "CREATE TABLE IF NOT EXISTS size_chart (id BIGINT PRIMARY KEY AUTO_INCREMENT, product_id BIGINT NOT NULL, size_label VARCHAR(20) NOT NULL, bust_cm DECIMAL(6,2) NOT NULL, waist_cm DECIMAL(6,2) NOT NULL, hips_cm DECIMAL(6,2) NOT NULL, CONSTRAINT fk_size_product FOREIGN KEY(product_id) REFERENCES products(id) ON DELETE CASCADE)",
        "CREATE TABLE IF NOT EXISTS fit_profiles (id BIGINT PRIMARY KEY AUTO_INCREMENT, user_id BIGINT NOT NULL UNIQUE, bust_cm DECIMAL(6,2), waist_cm DECIMAL(6,2), hips_cm DECIMAL(6,2), height_cm DECIMAL(6,2), fit_preference VARCHAR(20) DEFAULT 'REGULAR', updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP, CONSTRAINT fk_profile_user FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE)",
        "CREATE TABLE IF NOT EXISTS recommendations (id BIGINT PRIMARY KEY AUTO_INCREMENT, user_id BIGINT NOT NULL, product_id BIGINT NOT NULL, size_label VARCHAR(20) NOT NULL, score DECIMAL(8,3) NOT NULL, explanation VARCHAR(700), created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE, FOREIGN KEY(product_id) REFERENCES products(id) ON DELETE CASCADE)",
        "CREATE TABLE IF NOT EXISTS saved_products (user_id BIGINT NOT NULL, product_id BIGINT NOT NULL, created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, PRIMARY KEY(user_id,product_id), FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE, FOREIGN KEY(product_id) REFERENCES products(id) ON DELETE CASCADE)",
        "CREATE TABLE IF NOT EXISTS design_sessions (id BIGINT PRIMARY KEY AUTO_INCREMENT, user_id BIGINT NOT NULL, design_name VARCHAR(120) NOT NULL, top_color VARCHAR(40), bottom_color VARCHAR(40), style_name VARCHAR(80), notes VARCHAR(500), created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE)",
        "CREATE TABLE IF NOT EXISTS recommendation_feedback (id BIGINT PRIMARY KEY AUTO_INCREMENT, user_id BIGINT NOT NULL, product_id BIGINT NOT NULL, rating INT NOT NULL, comment VARCHAR(500), created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE, FOREIGN KEY(product_id) REFERENCES products(id) ON DELETE CASCADE)",
        // ---- new in this version
        "CREATE TABLE IF NOT EXISTS privacy_consents (user_id BIGINT PRIMARY KEY, photo_consent BOOLEAN NOT NULL DEFAULT FALSE, consented_at TIMESTAMP NULL, updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP, FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE)",
        "CREATE TABLE IF NOT EXISTS orders (id BIGINT PRIMARY KEY AUTO_INCREMENT, user_id BIGINT NOT NULL, product_id BIGINT NOT NULL, size_label VARCHAR(20) NOT NULL, quantity INT NOT NULL DEFAULT 1, unit_price DECIMAL(10,2) NOT NULL, total DECIMAL(10,2) NOT NULL, payment_method VARCHAR(20) NOT NULL, status VARCHAR(20) NOT NULL DEFAULT 'PLACED', ship_name VARCHAR(120) NOT NULL, ship_phone VARCHAR(40), ship_address VARCHAR(300) NOT NULL, ship_city VARCHAR(80), gift_id BIGINT NULL, created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE, FOREIGN KEY(product_id) REFERENCES products(id) ON DELETE CASCADE)",
        "CREATE TABLE IF NOT EXISTS gift_requests (id BIGINT PRIMARY KEY AUTO_INCREMENT, token VARCHAR(64) NOT NULL UNIQUE, buyer_id BIGINT NOT NULL, product_id BIGINT NOT NULL, recipient_name VARCHAR(120) NOT NULL, status VARCHAR(20) NOT NULL DEFAULT 'PENDING', recipient_size VARCHAR(20) NULL, expires_at DATETIME NOT NULL, created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, FOREIGN KEY(buyer_id) REFERENCES users(id) ON DELETE CASCADE, FOREIGN KEY(product_id) REFERENCES products(id) ON DELETE CASCADE)",
        // ---- panels: brand admin console and AZITA console
        "CREATE TABLE IF NOT EXISTS platform_settings (skey VARCHAR(60) PRIMARY KEY, svalue VARCHAR(200) NOT NULL, updated_by BIGINT NULL, updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP)",
        "CREATE TABLE IF NOT EXISTS audit_log (id BIGINT PRIMARY KEY AUTO_INCREMENT, actor_id BIGINT NULL, actor_role VARCHAR(20), action VARCHAR(60) NOT NULL, detail VARCHAR(500), created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)",
        "CREATE TABLE IF NOT EXISTS brand_options (id BIGINT PRIMARY KEY AUTO_INCREMENT, brand_id BIGINT NOT NULL, kind VARCHAR(10) NOT NULL, name VARCHAR(80) NOT NULL, value VARCHAR(120), active BOOLEAN NOT NULL DEFAULT TRUE, created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, FOREIGN KEY(brand_id) REFERENCES brands(id) ON DELETE CASCADE)",
        "CREATE TABLE IF NOT EXISTS exchange_requests (id BIGINT PRIMARY KEY AUTO_INCREMENT, order_id BIGINT NOT NULL, user_id BIGINT NOT NULL, brand_id BIGINT NOT NULL, product_id BIGINT NOT NULL, current_size VARCHAR(20) NOT NULL, requested_size VARCHAR(20) NOT NULL, reason VARCHAR(300), status VARCHAR(20) NOT NULL DEFAULT 'PENDING', brand_note VARCHAR(300), created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP, FOREIGN KEY(order_id) REFERENCES orders(id) ON DELETE CASCADE, FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE, FOREIGN KEY(brand_id) REFERENCES brands(id) ON DELETE CASCADE, FOREIGN KEY(product_id) REFERENCES products(id) ON DELETE CASCADE)",
        "CREATE TABLE IF NOT EXISTS booth_locations (id BIGINT PRIMARY KEY AUTO_INCREMENT, brand_id BIGINT NOT NULL, name VARCHAR(120) NOT NULL, city VARCHAR(80) NOT NULL, address VARCHAR(300), booth_code VARCHAR(30) NOT NULL UNIQUE, status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE', created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, FOREIGN KEY(brand_id) REFERENCES brands(id) ON DELETE CASCADE)",
        "CREATE TABLE IF NOT EXISTS support_tickets (id BIGINT PRIMARY KEY AUTO_INCREMENT, brand_id BIGINT NOT NULL, booth_id BIGINT NULL, subject VARCHAR(160) NOT NULL, description VARCHAR(600), priority VARCHAR(10) NOT NULL DEFAULT 'NORMAL', status VARCHAR(20) NOT NULL DEFAULT 'OPEN', raised_by BIGINT NULL, resolution VARCHAR(500), handled_by BIGINT NULL, created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP, FOREIGN KEY(brand_id) REFERENCES brands(id) ON DELETE CASCADE, FOREIGN KEY(booth_id) REFERENCES booth_locations(id) ON DELETE SET NULL)",
        "CREATE TABLE IF NOT EXISTS brand_integrations (brand_id BIGINT PRIMARY KEY, platform VARCHAR(40) NOT NULL DEFAULT 'Website', site_url VARCHAR(300), api_key VARCHAR(80), status VARCHAR(20) NOT NULL DEFAULT 'NOT_CONNECTED', calls BIGINT NOT NULL DEFAULT 0, last_call TIMESTAMP NULL, last_check TIMESTAMP NULL, check_note VARCHAR(200), updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP, FOREIGN KEY(brand_id) REFERENCES brands(id) ON DELETE CASCADE)",
        "CREATE TABLE IF NOT EXISTS brand_contracts (id BIGINT PRIMARY KEY AUTO_INCREMENT, brand_id BIGINT NOT NULL, plan VARCHAR(20) NOT NULL, monthly_fee DECIMAL(10,2) NOT NULL DEFAULT 0, booth_limit INT NOT NULL DEFAULT 0, start_date DATE NOT NULL, end_date DATE NOT NULL, status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE', notes VARCHAR(300), created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, FOREIGN KEY(brand_id) REFERENCES brands(id) ON DELETE CASCADE)",
        "CREATE TABLE IF NOT EXISTS ml_models (id BIGINT PRIMARY KEY AUTO_INCREMENT, version INT NOT NULL, status VARCHAR(20) NOT NULL DEFAULT 'ARCHIVED', adjust_cm DECIMAL(5,2) NOT NULL DEFAULT 0, samples INT NOT NULL DEFAULT 0, tight_n INT NOT NULL DEFAULT 0, true_n INT NOT NULL DEFAULT 0, loose_n INT NOT NULL DEFAULT 0, note VARCHAR(300), trained_by BIGINT NULL, created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)"
    };

    static void ensure() throws Exception {
        try (Connection c = Database.connect()) {
            try (Statement s = c.createStatement()) { for (String ddl : TABLES) s.execute(ddl); }
            addColumn(c, "products", "audience", "VARCHAR(20) NOT NULL DEFAULT 'Women'");
            addColumn(c, "products", "chart_version", "INT NOT NULL DEFAULT 1");
            addColumn(c, "size_chart", "version", "INT NOT NULL DEFAULT 1");
            addColumn(c, "recommendations", "chart_version", "INT NOT NULL DEFAULT 1");
            addColumn(c, "recommendations", "alt_size", "VARCHAR(20) NULL");
            addColumn(c, "recommendations", "match_pct", "DECIMAL(5,1) NULL");
            addColumn(c, "recommendation_feedback", "fit_result", "VARCHAR(20) NULL");
            addColumn(c, "recommendation_feedback", "recommendation_id", "BIGINT NULL");
            addColumn(c, "fit_profiles", "audience", "VARCHAR(20) NULL");
            addColumn(c, "fit_profiles", "build", "VARCHAR(20) NULL");
            addColumn(c, "design_sessions", "layer_color", "VARCHAR(40) NULL");
            addColumn(c, "design_sessions", "figure", "VARCHAR(4) NULL");
            upgradeRoles(c);
            addColumn(c, "users", "brand_id", "BIGINT NULL");
            addColumn(c, "users", "status", "VARCHAR(20) NOT NULL DEFAULT 'ACTIVE'");
            addColumn(c, "users", "last_login", "TIMESTAMP NULL");
            addColumn(c, "brands", "status", "VARCHAR(20) NOT NULL DEFAULT 'ACTIVE'");
            addColumn(c, "brands", "contact_email", "VARCHAR(180) NULL");
            addColumn(c, "brands", "website", "VARCHAR(300) NULL");
            seed(c);
            seedPanels(c);
        }
    }

    /** The users.role column started as SHOPPER / BRAND_ADMIN; the AZITA console adds two staff roles. */
    private static void upgradeRoles(Connection c) throws SQLException {
        String type = null;
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("SELECT COLUMN_TYPE FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='users' AND COLUMN_NAME='role'")) {
            if (r.next()) type = r.getString(1);
        }
        if (type != null && !type.contains("AZITA_TECH")) {
            try (Statement s = c.createStatement()) { s.execute("ALTER TABLE users MODIFY role ENUM('SHOPPER','BRAND_ADMIN','AZITA_ADMIN','AZITA_TECH') NOT NULL DEFAULT 'SHOPPER'"); }
            System.out.println("Database upgraded: users.role now has the AZITA staff roles");
        }
    }

    private static boolean hasColumn(Connection c, String table, String column) throws SQLException {
        try (ResultSet r = c.getMetaData().getColumns(c.getCatalog(), null, table, column)) { return r.next(); }
    }

    private static void addColumn(Connection c, String table, String column, String ddl) throws SQLException {
        if (hasColumn(c, table, column)) return;
        try (Statement s = c.createStatement()) { s.execute("ALTER TABLE " + table + " ADD COLUMN " + column + " " + ddl); }
        System.out.println("Database upgraded: added " + table + "." + column);
    }

    // ---------------------------------------------------------------- demo data
    private record Item(String brand, String name, String category, String audience, String description, int price, String image, String chart) {}

    private static final String W_FIT = "S,86,70,94;M,92,76,100;L,98,82,106;XL,106,90,114";
    private static final String W_NORTH = "XS,80,62,88;S,84,66,92;M,90,72,98;L,96,78,104;XL,102,84,110";
    private static final String M_FIT = "S,92,78,95;M,98,84,101;L,104,90,107;XL,110,96,113";
    private static final String M_NORTH = "S,90,76,93;M,96,82,99;L,102,88,105;XL,108,94,111;XXL,114,100,117";

    private static final List<Item> ITEMS = List.of(
        new Item("FitNova Studio", "Classic Linen Shirt", "Tops", "Women", "Breathable everyday linen shirt with a high collar and full-length sleeves.", 3490, "/images/products/linen-shirt.svg", W_FIT),
        new Item("FitNova Studio", "Everyday Wide-Leg Trousers", "Bottoms", "Women", "Relaxed tailored trousers with an easy drape and a full-length hem.", 4290, "/images/products/wide-trousers.svg", W_FIT),
        new Item("FitNova Studio", "Soft Knit Midi Dress", "Dresses", "Women", "A versatile long-sleeve knit dress for day-to-evening styling.", 5990, "/images/products/knit-midi-dress.svg", W_FIT),
        new Item("FitNova Studio", "Relaxed Everyday Blazer", "Outerwear", "Women", "A relaxed layer to elevate everyday outfits.", 7490, "/images/products/relaxed-blazer.svg", W_FIT),
        new Item("FitNova Studio", "Modest Maxi Shirt Dress", "Dresses", "Women", "A button-through maxi dress with long sleeves and an ankle-length skirt.", 6490, "/images/products/maxi-shirt-dress.svg", W_FIT),
        new Item("FitNova Studio", "Oxford Button-Down Shirt", "Tops", "Men", "A crisp cotton oxford with a soft collar and long sleeves.", 3990, "/images/products/oxford-shirt.svg", M_FIT),
        new Item("FitNova Studio", "Tailored Everyday Chinos", "Bottoms", "Men", "Straight-leg chinos in a stretch cotton twill.", 4590, "/images/products/chinos.svg", M_FIT),
        new Item("FitNova Studio", "Cotton Fleece Hoodie", "Outerwear", "Men", "A soft brushed-fleece hoodie with a kangaroo pocket.", 4990, "/images/products/hoodie.svg", M_FIT),
        new Item("Northline Atelier", "Pleated Midi Skirt", "Bottoms", "Women", "A fluid pleated skirt that falls below the knee.", 4790, "/images/products/pleated-skirt.svg", W_NORTH),
        new Item("Northline Atelier", "Longline Knit Cardigan", "Outerwear", "Women", "An open-front cardigan that layers over everything.", 6990, "/images/products/long-cardigan.svg", W_NORTH),
        new Item("Northline Atelier", "Ribbed Turtleneck Knit", "Tops", "Women", "A snug ribbed turtleneck with full sleeves.", 3890, "/images/products/turtleneck-knit.svg", W_NORTH),
        new Item("Northline Atelier", "Wool-Blend Overcoat", "Outerwear", "Men", "A knee-length overcoat in a warm wool blend.", 12990, "/images/products/wool-overcoat.svg", M_NORTH),
        new Item("Northline Atelier", "Merino Crew Sweater", "Tops", "Men", "A fine-gauge merino crew-neck sweater.", 5490, "/images/products/crew-sweater.svg", M_NORTH),
        new Item("Northline Atelier", "Embroidered Printed Kurta Set", "Dresses", "Women", "A printed kurta with embroidered neckline and cuffs, styled with matching straight trousers.", 8490, "/images/products/knit-midi-dress.svg", W_NORTH),
        new Item("FitNova Studio", "Waffle-Knit Henley", "Tops", "Men", "A textured waffle-knit henley with a relaxed fit and a soft button placket.", 4290, "/images/products/crew-sweater.svg", M_FIT),
        new Item("Northline Atelier", "Washed Wide-Leg Jeans", "Bottoms", "Men", "Loose wide-leg jeans in a faded mid-blue wash with a full-length hem.", 5990, "/images/products/chinos.svg", M_NORTH),
        new Item("FitNova Studio", "Washed Quarter-Zip Sweatshirt", "Tops", "Men", "A boxy garment-washed sweatshirt with a quarter-zip collar and dropped shoulders.", 5290, "/images/products/hoodie.svg", M_FIT),
        new Item("Northline Atelier", "Pleated Wide-Leg Trousers", "Bottoms", "Men", "Pleated trousers in a fine pinstripe weave with a high rise and a wide, easy leg.", 5490, "/images/products/chinos.svg", M_NORTH),
        new Item("FitNova Studio", "Oversized Knit Polo", "Tops", "Men", "A drop-shoulder knit polo with short ribbed sleeves and a relaxed, boxy shape.", 4690, "/images/products/oxford-shirt.svg", M_FIT),
        new Item("Northline Atelier", "Ribbed Knit Polo", "Tops", "Men", "A fitted ribbed polo with an open collar and short sleeves.", 4490, "/images/products/oxford-shirt.svg", M_NORTH)
    );

    private static void seed(Connection c) throws Exception {
        Map<String, Long> brandIds = new HashMap<>();
        for (String[] b : new String[][]{{"FitNova Studio", "Demo partner brand"}, {"Northline Atelier", "Second pilot brand with a slimmer fit"}}) {
            long id = findId(c, "SELECT id FROM brands WHERE name=?", b[0]);
            if (id == 0) {
                try (PreparedStatement p = c.prepareStatement("INSERT INTO brands(name,description) VALUES(?,?)", Statement.RETURN_GENERATED_KEYS)) {
                    p.setString(1, b[0]); p.setString(2, b[1]); p.executeUpdate();
                    try (ResultSet r = p.getGeneratedKeys()) { r.next(); id = r.getLong(1); }
                }
            }
            brandIds.put(b[0], id);
        }
        for (Item it : ITEMS) {
            long pid = findId(c, "SELECT id FROM products WHERE name=?", it.name());
            if (pid == 0) {
                try (PreparedStatement p = c.prepareStatement("INSERT INTO products(brand_id,name,category,audience,description,price,image_url) VALUES(?,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
                    p.setLong(1, brandIds.get(it.brand())); p.setString(2, it.name()); p.setString(3, it.category()); p.setString(4, it.audience());
                    p.setString(5, it.description()); p.setInt(6, it.price()); p.setString(7, it.image()); p.executeUpdate();
                    try (ResultSet r = p.getGeneratedKeys()) { r.next(); pid = r.getLong(1); }
                }
            } else {
                // older databases point at web photos: switch them to the bundled illustrations
                try (PreparedStatement p = c.prepareStatement("UPDATE products SET image_url=? WHERE id=? AND (image_url IS NULL OR image_url='' OR image_url LIKE 'http%')")) {
                    p.setString(1, it.image()); p.setLong(2, pid); p.executeUpdate();
                }
            }
            long rows = findId(c, "SELECT COUNT(*) FROM size_chart WHERE product_id=?", pid);
            if (rows == 0) {
                try (PreparedStatement p = c.prepareStatement("INSERT INTO size_chart(product_id,size_label,bust_cm,waist_cm,hips_cm,version) VALUES(?,?,?,?,?,1)")) {
                    for (String row : it.chart().split(";")) {
                        String[] f = row.split(",");
                        p.setLong(1, pid); p.setString(2, f[0]); p.setDouble(3, Double.parseDouble(f[1])); p.setDouble(4, Double.parseDouble(f[2])); p.setDouble(5, Double.parseDouble(f[3]));
                        p.addBatch();
                    }
                    p.executeBatch();
                }
            }
        }
        if (!ADMIN_EMAIL.isEmpty() && !ADMIN_PASSWORD.isEmpty() && findId(c, "SELECT id FROM users WHERE email=?", ADMIN_EMAIL) == 0) {
            try (PreparedStatement p = c.prepareStatement("INSERT INTO users(full_name,email,password_hash,role) VALUES(?,?,?,'BRAND_ADMIN')")) {
                p.setString(1, "Brand Admin"); p.setString(2, ADMIN_EMAIL); p.setString(3, PasswordUtil.hash(ADMIN_PASSWORD)); p.executeUpdate();
            }
            System.out.println("Brand admin created: " + ADMIN_EMAIL);
        }
    }

    // ------------------------------------------------------- panel demo data
    private static void seedPanels(Connection c) throws Exception {
        for (String[] d : Platform.SETTINGS) {
            try (PreparedStatement p = c.prepareStatement("INSERT IGNORE INTO platform_settings(skey,svalue) VALUES(?,?)")) { p.setString(1, d[0]); p.setString(2, d[3]); p.executeUpdate(); }
        }
        long fit = findId(c, "SELECT id FROM brands WHERE name=?", "FitNova Studio"), north = findId(c, "SELECT id FROM brands WHERE name=?", "Northline Atelier");
        try (PreparedStatement p = c.prepareStatement("UPDATE users SET brand_id=? WHERE email=? AND brand_id IS NULL")) { p.setLong(1, fit); p.setString(2, ADMIN_EMAIL); p.executeUpdate(); }
        ensureUser(c, "Northline Admin", NORTHLINE_EMAIL, NORTHLINE_PASSWORD, Platform.BRAND_ADMIN, north);
        ensureUser(c, "AZITA Admin", AZITA_EMAIL, AZITA_PASSWORD, Platform.AZITA_ADMIN, 0);
        ensureUser(c, "AZITA Tech Team", TECH_EMAIL, TECH_PASSWORD, Platform.AZITA_TECH, 0);

        // one contract, one integration row and a few booths / options per demo brand
        if (findId(c, "SELECT COUNT(*) FROM brand_contracts WHERE brand_id=?", fit) == 0)
            exec(c, "INSERT INTO brand_contracts(brand_id,plan,monthly_fee,booth_limit,start_date,end_date,status,notes) VALUES(" + fit + ",'Standard',45000,3,CURDATE() - INTERVAL 60 DAY,CURDATE() + INTERVAL 305 DAY,'ACTIVE','Pilot partner, web widget plus in-store booths')");
        if (findId(c, "SELECT COUNT(*) FROM brand_contracts WHERE brand_id=?", north) == 0)
            exec(c, "INSERT INTO brand_contracts(brand_id,plan,monthly_fee,booth_limit,start_date,end_date,status,notes) VALUES(" + north + ",'Pilot',15000,1,CURDATE() - INTERVAL 30 DAY,CURDATE() + INTERVAL 150 DAY,'ACTIVE','Six-month pilot')");
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("SELECT id FROM brands")) {
            List<Long> ids = new ArrayList<>();
            while (r.next()) ids.add(r.getLong(1));
            for (long id : ids) {
                if (findId(c, "SELECT COUNT(*) FROM brand_integrations WHERE brand_id=?", id) == 0) {
                    try (PreparedStatement p = c.prepareStatement("INSERT INTO brand_integrations(brand_id,api_key) VALUES(?,?)")) { p.setLong(1, id); p.setString(2, newApiKey()); p.executeUpdate(); }
                }
            }
        }
        if (findId(c, "SELECT COUNT(*) FROM booth_locations WHERE brand_id=?", fit) == 0) {
            booth(c, fit, "Packages Mall booth", "Lahore", "Ground floor, Packages Mall, Walton Road", "FNB-LHR-01");
            booth(c, fit, "Centaurus booth", "Islamabad", "Level 2, Centaurus Mall, F-8", "FNB-ISB-01");
        }
        if (findId(c, "SELECT COUNT(*) FROM booth_locations WHERE brand_id=?", north) == 0)
            booth(c, north, "Dolmen Mall booth", "Karachi", "Level 1, Dolmen Mall Clifton", "FNB-KHI-01");
        if (findId(c, "SELECT COUNT(*) FROM brand_options WHERE brand_id=?", fit) == 0) {
            for (String[] o : new String[][]{{"COLOUR", "Ivory", "#f2ead8"}, {"COLOUR", "Olive", "#6b6f3a"}, {"COLOUR", "Blush", "#e4b7b0"}, {"COLOUR", "Navy", "#1f2f4b"}, {"COLOUR", "Terracotta", "#b9603f"},
                    {"DESIGN", "Minimal", "Plain fronts, no prints"}, {"DESIGN", "Smart casual", "Structured layer over a simple base"}, {"DESIGN", "Elegant", "Longer lengths and softer fabrics"}}) option(c, fit, o[0], o[1], o[2]);
        }
        if (findId(c, "SELECT COUNT(*) FROM brand_options WHERE brand_id=?", north) == 0) {
            for (String[] o : new String[][]{{"COLOUR", "Charcoal", "#36393d"}, {"COLOUR", "Camel", "#b58a5a"}, {"COLOUR", "Dusty rose", "#c9959b"}, {"COLOUR", "Sage", "#8a9a82"},
                    {"DESIGN", "Layered knit", "Cardigans and knits that layer"}, {"DESIGN", "Tailored", "Sharper cuts and pleats"}}) option(c, north, o[0], o[1], o[2]);
        }
        if (findId(c, "SELECT COUNT(*) FROM ml_models WHERE version>=?", 1) == 0)
            exec(c, "INSERT INTO ml_models(version,status,adjust_cm,samples,note) VALUES(1,'ACTIVE',0,0,'Baseline: size-chart matching with no calibration')");
        TechApi.loadCalibration(c);
    }

    static String newApiKey() { return "fnk_" + FitNovaServer.token().substring(0, 32); }

    private static void ensureUser(Connection c, String name, String email, String password, String role, long brandId) throws Exception {
        if (email.isEmpty() || password.isEmpty() || findId(c, "SELECT id FROM users WHERE email=?", email) != 0) return;
        try (PreparedStatement p = c.prepareStatement("INSERT INTO users(full_name,email,password_hash,role,brand_id) VALUES(?,?,?,?,?)")) {
            p.setString(1, name); p.setString(2, email); p.setString(3, PasswordUtil.hash(password)); p.setString(4, role);
            if (brandId > 0) p.setLong(5, brandId); else p.setNull(5, Types.BIGINT);
            p.executeUpdate();
        }
        System.out.println(role + " account created: " + email);
    }
    private static void booth(Connection c, long brand, String name, String city, String address, String code) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("INSERT IGNORE INTO booth_locations(brand_id,name,city,address,booth_code) VALUES(?,?,?,?,?)")) {
            p.setLong(1, brand); p.setString(2, name); p.setString(3, city); p.setString(4, address); p.setString(5, code); p.executeUpdate();
        }
    }
    private static void option(Connection c, long brand, String kind, String name, String value) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("INSERT INTO brand_options(brand_id,kind,name,value) VALUES(?,?,?,?)")) {
            p.setLong(1, brand); p.setString(2, kind); p.setString(3, name); p.setString(4, value); p.executeUpdate();
        }
    }
    private static void exec(Connection c, String sql) throws SQLException { try (Statement s = c.createStatement()) { s.executeUpdate(sql); } }

    private static long findId(Connection c, String sql, Object arg) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(sql)) {
            p.setObject(1, arg);
            try (ResultSet r = p.executeQuery()) { return r.next() ? r.getLong(1) : 0; }
        }
    }
}
