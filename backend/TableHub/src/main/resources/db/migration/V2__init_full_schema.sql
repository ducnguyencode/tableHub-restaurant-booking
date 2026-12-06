-- ============================================================================
-- TableHub - Seed Data (V2)
-- ============================================================================

-- 1. USER (Password: 123456)
INSERT INTO `user` (id, full_name, email, password_hash, phone, platform_role, status, created_at) VALUES
(1, 'System Admin', 'admin@tablehub.com', '$2a$10$XQ.x4.5W4V.w4V.w4V.w4e', '0901234567', 'ADMIN', 'ACTIVE', NOW()),
(2, 'Nguyen Van Owner', 'owner1@gmail.com', '$2a$10$XQ.x4.5W4V.w4V.w4V.w4e', '0902345678', 'USER', 'ACTIVE', NOW()),
(3, 'Tran Thi Owner', 'owner2@gmail.com', '$2a$10$XQ.x4.5W4V.w4V.w4V.w4e', '0903456789', 'USER', 'ACTIVE', NOW()),
(4, 'Le Van Customer', 'customer1@gmail.com', '$2a$10$XQ.x4.5W4V.w4V.w4V.w4e', '0904567890', 'USER', 'ACTIVE', NOW());

-- 2. BRAND (Có owner_id)
INSERT INTO brand (id, owner_id, name, slug, logo_url, description, status, created_at) VALUES
(1, 2, 'Gogi House', 'gogi-house', 'https://res.cloudinary.com/demo/gogi.png', 'Korean BBQ Chain', 'ACTIVE', NOW()),
(2, 3, 'Ha Noi Pho', 'ha-noi-pho', 'https://res.cloudinary.com/demo/pho.png', 'Traditional Vietnamese Noodle', 'ACTIVE', NOW());

-- 3. RESTAURANT (KHÔNG CÓ owner_id)
INSERT INTO restaurant (id, brand_id, name, slug, description, address, district, city, latitude, longitude, phone, cuisine_type, slot_step_minutes, estimated_turn_minutes, status, created_at) VALUES
(1, 1, 'Gogi House - District 1', 'gogi-house-district-1', 'Korean BBQ', '123 Le Loi', 'District 1', 'Ho Chi Minh', 10.771, 106.698, '0281234567', 'Korean', 30, 120, 'ACTIVE', NOW()),
(2, 1, 'Gogi House - District 7', 'gogi-house-district-7', 'Korean BBQ', '456 Nguyen Van Linh', 'District 7', 'Ho Chi Minh', 10.733, 106.721, '0281234568', 'Korean', 30, 120, 'ACTIVE', NOW()),
(3, 2, 'Pho Ha Noi - Bat Dan', 'pho-ha-noi-bat-dan', 'Vietnamese Noodle', '12 Bat Dan', 'Hoan Kiem', 'Ha Noi', 21.034, 105.849, '0241234567', 'Vietnamese', 15, 60, 'ACTIVE', NOW());

-- 4. RESTAURANT_MEMBER (Phân quyền OWNER cho user)
INSERT INTO restaurant_member (id, restaurant_id, user_id, member_role, status, created_at) VALUES
(1, 1, 2, 'OWNER', 'ACTIVE', NOW()),
(2, 2, 2, 'OWNER', 'ACTIVE', NOW()),
(3, 3, 3, 'OWNER', 'ACTIVE', NOW());

-- 5. MENU_CATEGORY (Bắt buộc phải có để menu_item có category_id)
INSERT INTO menu_category (id, restaurant_id, name, sort_order, is_active) VALUES
(1, 1, 'BBQ Sets', 1, TRUE),
(2, 3, 'Noodles', 1, TRUE);

-- 6. MENU_ITEM (KHÔNG CÓ slug, bắt buộc có category_id)
INSERT INTO menu_item (id, restaurant_id, category_id, name, description, price, is_signature, status, created_at) VALUES
(1, 1, 1, 'Korean BBQ Set A', 'Beef, pork, side dishes', 350000, TRUE, 'AVAILABLE', NOW()),
(2, 1, 1, 'Kimchi Soup', 'Spicy kimchi soup with pork', 120000, FALSE, 'AVAILABLE', NOW()),
(3, 3, 2, 'Special Beef Pho', 'Traditional Hanoi Pho', 70000, TRUE, 'AVAILABLE', NOW());

-- 7. DINING_TABLE
INSERT INTO dining_table (id, restaurant_id, area_name, table_code, min_party_size, capacity, is_active) VALUES
(1, 1, 'Main Hall', 'T01', 1, 2, TRUE),
(2, 1, 'Main Hall', 'T02', 2, 4, TRUE),
(3, 1, 'VIP Room', 'VIP01', 6, 10, TRUE),
(4, 3, 'Ground Floor', 'P01', 1, 2, TRUE),
(5, 3, 'Ground Floor', 'P02', 2, 4, TRUE);

-- 8. OPENING_HOUR (day_of_week là INT: 1=Thứ 2, 2=Thứ 3...)
INSERT INTO opening_hour (id, restaurant_id, day_of_week, shift_name, opens_at, closes_at) VALUES
(1, 1, 1, 'Morning', '10:00:00', '14:00:00'),
(2, 1, 1, 'Evening', '17:00:00', '22:00:00'),
(3, 3, 1, 'All Day', '06:00:00', '21:00:00');