-- ==========================================================
-- V2__init_full_schema.sql (Updated with owner_id)
-- Description: Seed data for development and testing
-- ==========================================================

-- 1. USER (Password for all accounts is '123456')
INSERT INTO user (id, full_name, email, password_hash, phone, platform_role, status, created_at) VALUES
(1, 'System Admin', 'admin@tablehub.com', '$2a$10$XQ.x4.5W4V.w4V.w4V.w4e', '0901234567', 'ADMIN', 'ACTIVE', NOW()),
(2, 'Nguyen Van Owner', 'owner1@gmail.com', '$2a$10$XQ.x4.5W4V.w4V.w4V.w4e', '0902345678', 'USER', 'ACTIVE', NOW()),
(3, 'Tran Thi Owner', 'owner2@gmail.com', '$2a$10$XQ.x4.5W4V.w4V.w4V.w4e', '0903456789', 'USER', 'ACTIVE', NOW()),
(4, 'Le Van Customer', 'customer1@gmail.com', '$2a$10$XQ.x4.5W4V.w4V.w4V.w4e', '0904567890', 'USER', 'ACTIVE', NOW()),
(5, 'Pham Thi Customer', 'customer2@gmail.com', '$2a$10$XQ.x4.5W4V.w4V.w4V.w4e', '0905678901', 'USER', 'ACTIVE', NOW());

-- 2. BRAND
INSERT INTO brand (id, name, description, logo_url, status, created_at) VALUES
(1, 'Gogi House', 'Korean BBQ Chain', 'https://res.cloudinary.com/demo/gogi.png', 'ACTIVE', NOW()),
(2, 'Ha Noi Pho', 'Traditional Vietnamese Noodle', 'https://res.cloudinary.com/demo/pho.png', 'ACTIVE', NOW());

-- 3. RESTAURANT (Added owner_id)
INSERT INTO restaurant (id, brand_id, owner_id, name, address, city, district, latitude, longitude, phone, cuisine_type, status, estimated_turn_minutes, slot_step_minutes, created_at) VALUES
(1, 1, 2, 'Gogi House - District 1', '123 Le Loi', 'Ho Chi Minh', 'District 1', 10.771, 106.698, '0281234567', 'Korean', 'ACTIVE', 120, 30, NOW()),
(2, 1, 2, 'Gogi House - District 7', '456 Nguyen Van Linh', 'Ho Chi Minh', 'District 7', 10.733, 106.721, '0281234568', 'Korean', 'ACTIVE', 120, 30, NOW()),
(3, 2, 3, 'Pho Ha Noi - Bat Dan', '12 Bat Dan', 'Ha Noi', 'Hoan Kiem', 21.034, 105.849, '0241234567', 'Vietnamese', 'ACTIVE', 60, 15, NOW()),
(4, NULL, 3, 'The Coffee House', '789 Nguyen Trai', 'Ho Chi Minh', 'District 5', 10.754, 106.682, '0281234569', 'Cafe', 'PENDING_APPROVAL', 90, 30, NOW()),
(5, NULL, 3, 'Buffet Sen', '101 Nguyen Binh Khiem', 'Ho Chi Minh', 'District 1', 10.789, 106.701, '0281234570', 'Buffet', 'ACTIVE', 180, 30, NOW());

-- 4. RESTAURANT_MEMBER
INSERT INTO restaurant_member (id, restaurant_id, user_id, member_role, status, created_at) VALUES
(1, 1, 2, 'OWNER', 'ACTIVE', NOW()),
(2, 2, 2, 'OWNER', 'ACTIVE', NOW()),
(3, 3, 3, 'OWNER', 'ACTIVE', NOW()),
(4, 5, 3, 'OWNER', 'ACTIVE', NOW());

-- 5. DINING_TABLE
INSERT INTO dining_table (id, restaurant_id, table_code, capacity, min_party_size, is_active, area_name, created_at) VALUES
(1, 1, 'T01', 2, 1, TRUE, 'Main Hall', NOW()),
(2, 1, 'T02', 4, 2, TRUE, 'Main Hall', NOW()),
(3, 1, 'VIP01', 10, 6, TRUE, 'VIP Room', NOW()),
(4, 3, 'P01', 2, 1, TRUE, 'Ground Floor', NOW()),
(5, 3, 'P02', 4, 2, TRUE, 'Ground Floor', NOW()),
(6, 5, 'B01', 4, 2, TRUE, 'Buffet Area', NOW()),
(7, 5, 'B02', 8, 4, TRUE, 'Buffet Area', NOW());

-- 6. OPENING_HOUR
INSERT INTO opening_hour (id, restaurant_id, day_of_week, opens_at, closes_at) VALUES
(1, 1, 'MONDAY', '10:00:00', '22:00:00'),
(2, 1, 'TUESDAY', '10:00:00', '22:00:00'),
(3, 3, 'MONDAY', '06:00:00', '14:00:00'),
(4, 3, 'MONDAY', '17:00:00', '21:00:00');

-- 7. MENU_ITEM
INSERT INTO menu_item (id, restaurant_id, name, price, description, is_signature, status, created_at) VALUES
(1, 1, 'Korean BBQ Set A', 350000, 'Beef, pork, side dishes', TRUE, 'ACTIVE', NOW()),
(2, 1, 'Kimchi Soup', 120000, 'Spicy kimchi soup with pork', FALSE, 'ACTIVE', NOW()),
(3, 3, 'Special Beef Pho', 70000, 'Traditional Hanoi Pho', TRUE, 'ACTIVE', NOW());