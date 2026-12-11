CREATE DATABASE IF NOT EXISTS fitnova_db CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE fitnova_db;
CREATE TABLE IF NOT EXISTS users (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, full_name VARCHAR(120) NOT NULL,
 email VARCHAR(180) NOT NULL UNIQUE, password_hash VARCHAR(300) NOT NULL,
 role ENUM('SHOPPER','BRAND_ADMIN') NOT NULL DEFAULT 'SHOPPER', created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS brands (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, name VARCHAR(120) NOT NULL,
 description VARCHAR(500), created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS products (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, brand_id BIGINT NOT NULL,
 name VARCHAR(180) NOT NULL, category VARCHAR(80) NOT NULL, description TEXT,
 price DECIMAL(10,2) NOT NULL DEFAULT 0, image_url VARCHAR(700), active BOOLEAN NOT NULL DEFAULT TRUE,
 created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
 CONSTRAINT fk_product_brand FOREIGN KEY (brand_id) REFERENCES brands(id)
);
CREATE TABLE IF NOT EXISTS size_chart (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, product_id BIGINT NOT NULL,
 size_label VARCHAR(20) NOT NULL, bust_cm DECIMAL(6,2) NOT NULL,
 waist_cm DECIMAL(6,2) NOT NULL, hips_cm DECIMAL(6,2) NOT NULL,
 CONSTRAINT fk_size_product FOREIGN KEY(product_id) REFERENCES products(id) ON DELETE CASCADE
);
CREATE TABLE IF NOT EXISTS fit_profiles (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, user_id BIGINT NOT NULL UNIQUE,
 bust_cm DECIMAL(6,2), waist_cm DECIMAL(6,2), hips_cm DECIMAL(6,2), height_cm DECIMAL(6,2),
 fit_preference VARCHAR(20) DEFAULT 'REGULAR', updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
 CONSTRAINT fk_profile_user FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE
);
CREATE TABLE IF NOT EXISTS recommendations (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, user_id BIGINT NOT NULL, product_id BIGINT NOT NULL,
 size_label VARCHAR(20) NOT NULL, score DECIMAL(8,3) NOT NULL, explanation VARCHAR(700),
 created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
 FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE,
 FOREIGN KEY(product_id) REFERENCES products(id) ON DELETE CASCADE
);
CREATE TABLE IF NOT EXISTS saved_products (
 user_id BIGINT NOT NULL, product_id BIGINT NOT NULL, created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
 PRIMARY KEY(user_id,product_id), FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE,
 FOREIGN KEY(product_id) REFERENCES products(id) ON DELETE CASCADE
);
CREATE TABLE IF NOT EXISTS design_sessions (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, user_id BIGINT NOT NULL, design_name VARCHAR(120) NOT NULL,
 top_color VARCHAR(40), bottom_color VARCHAR(40), style_name VARCHAR(80), notes VARCHAR(500),
 created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
 FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE
);
CREATE TABLE IF NOT EXISTS recommendation_feedback (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, user_id BIGINT NOT NULL, product_id BIGINT NOT NULL,
 rating INT NOT NULL, comment VARCHAR(500), created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
 FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE,
 FOREIGN KEY(product_id) REFERENCES products(id) ON DELETE CASCADE
);
INSERT INTO brands(name,description) SELECT 'FitNova Studio','Demo partner brand' WHERE NOT EXISTS (SELECT 1 FROM brands WHERE name='FitNova Studio');
SET @brand_id=(SELECT id FROM brands WHERE name='FitNova Studio' LIMIT 1);
INSERT INTO products(brand_id,name,category,description,price,image_url)
SELECT @brand_id,'Classic Linen Shirt','Tops','Breathable everyday linen shirt.',3490,'https://images.unsplash.com/photo-1598033129183-c4f50c736f10'
WHERE NOT EXISTS (SELECT 1 FROM products WHERE name='Classic Linen Shirt');
INSERT INTO size_chart(product_id,size_label,bust_cm,waist_cm,hips_cm)
SELECT p.id,'S',86,70,94 FROM products p WHERE p.name='Classic Linen Shirt'
AND NOT EXISTS (SELECT 1 FROM size_chart z WHERE z.product_id=p.id AND z.size_label='S');
INSERT INTO size_chart(product_id,size_label,bust_cm,waist_cm,hips_cm)
SELECT p.id,'M',92,76,100 FROM products p WHERE p.name='Classic Linen Shirt'
AND NOT EXISTS (SELECT 1 FROM size_chart z WHERE z.product_id=p.id AND z.size_label='M');
INSERT INTO size_chart(product_id,size_label,bust_cm,waist_cm,hips_cm)
SELECT p.id,'L',98,82,106 FROM products p WHERE p.name='Classic Linen Shirt'
AND NOT EXISTS (SELECT 1 FROM size_chart z WHERE z.product_id=p.id AND z.size_label='L');
INSERT INTO size_chart(product_id,size_label,bust_cm,waist_cm,hips_cm)
SELECT p.id,'XL',106,90,114 FROM products p WHERE p.name='Classic Linen Shirt'
AND NOT EXISTS (SELECT 1 FROM size_chart z WHERE z.product_id=p.id AND z.size_label='XL');
INSERT INTO products(brand_id,name,category,description,price,image_url)
SELECT @brand_id,'Everyday Wide-Leg Trousers','Bottoms','Relaxed tailored trousers with an easy drape.',4290,'https://images.unsplash.com/photo-1594633312681-425c7b97ccd1'
WHERE NOT EXISTS (SELECT 1 FROM products WHERE name='Everyday Wide-Leg Trousers');
INSERT INTO products(brand_id,name,category,description,price,image_url)
SELECT @brand_id,'Soft Knit Midi Dress','Dresses','A versatile knit dress for day-to-evening styling.',5990,'https://images.unsplash.com/photo-1595777457583-95e059d581b8'
WHERE NOT EXISTS (SELECT 1 FROM products WHERE name='Soft Knit Midi Dress');
INSERT INTO products(brand_id,name,category,description,price,image_url)
SELECT @brand_id,'Relaxed Everyday Blazer','Outerwear','A relaxed layer to elevate everyday outfits.',7490,'https://images.unsplash.com/photo-1591047139829-d91aecb6caea'
WHERE NOT EXISTS (SELECT 1 FROM products WHERE name='Relaxed Everyday Blazer');
-- Demo size charts for each product. These are illustrative brand chart values.
INSERT INTO size_chart(product_id,size_label,bust_cm,waist_cm,hips_cm)
SELECT p.id,z.sz,z.b,z.w,z.h FROM products p JOIN (SELECT 'S' sz,86 b,70 w,94 h UNION ALL SELECT 'M',92,76,100 UNION ALL SELECT 'L',98,82,106 UNION ALL SELECT 'XL',106,90,114) z
WHERE p.name IN ('Everyday Wide-Leg Trousers','Soft Knit Midi Dress','Relaxed Everyday Blazer')
AND NOT EXISTS (SELECT 1 FROM size_chart c WHERE c.product_id=p.id AND c.size_label=z.sz);
