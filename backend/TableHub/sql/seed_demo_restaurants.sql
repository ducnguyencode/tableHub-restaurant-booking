-- Run against a development database initialized with the TableHub schema.
-- Run this command from the repository root.
-- mysql -u root -p project_sem4 < backend/TableHub/sql/seed_demo_restaurants.sql
-- To assign newly seeded restaurants to an existing active account, set
-- @tablehub_demo_owner_email to that account's email in the same MySQL session before running this file.

-- Match the catalog columns even if the database and client use different defaults.
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

DROP TEMPORARY TABLE IF EXISTS tablehub_demo_restaurant_seed;
CREATE TEMPORARY TABLE tablehub_demo_restaurant_seed (
    slug VARCHAR(200) PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    brand_slug VARCHAR(200),
    description VARCHAR(255) NOT NULL,
    address VARCHAR(255) NOT NULL,
    district VARCHAR(100) NOT NULL,
    city VARCHAR(100) NOT NULL,
    latitude DECIMAL(10, 8) NOT NULL,
    longitude DECIMAL(11, 8) NOT NULL,
    cuisine_type VARCHAR(100) NOT NULL,
    price_min BIGINT NOT NULL,
    price_max BIGINT NOT NULL,
    starter VARCHAR(200) NOT NULL,
    main_course VARCHAR(200) NOT NULL,
    signature_dish VARCHAR(200) NOT NULL,
    offer_title VARCHAR(200) NOT NULL,
    offer_description VARCHAR(255) NOT NULL,
    offer_type VARCHAR(30) NOT NULL,
    offer_value BIGINT NOT NULL,
    offer_days VARCHAR(50) NOT NULL,
    offer_starts TIME NOT NULL,
    offer_ends TIME NOT NULL,
    offer_min_guests INT NOT NULL
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

INSERT INTO tablehub_demo_restaurant_seed VALUES
    ('demo-lotus-kitchen-ben-thanh', 'Lotus Kitchen Ben Thanh', 'demo-lotus-kitchen',
     'Vietnamese comfort food and shared plates in central Ho Chi Minh City.',
     'Le Lai Street', 'District 1', 'Ho Chi Minh City', 10.771890, 106.697710,
     'Vietnamese', 85000, 260000, 'Fresh spring rolls', 'Grilled lemongrass chicken', 'Caramelized clay-pot fish',
     'Weekday lunch discount', 'Save 10% at weekday lunch for two or more guests.',
     'DISCOUNT_PERCENT', 10, '1,2,3,4,5', '11:00:00', '14:00:00', 2),
    ('demo-lotus-kitchen-thao-dien', 'Lotus Kitchen Thao Dien', 'demo-lotus-kitchen',
     'A neighborhood dining room serving seasonal Vietnamese dishes.',
     'Xuan Thuy Street', 'Thu Duc', 'Ho Chi Minh City', 10.805470, 106.731390,
     'Vietnamese', 105000, 320000, 'Green mango salad', 'Braised pork with eggs', 'Crispy turmeric pancakes',
     'Weekend starter', 'A complimentary starter for groups of four or more.',
     'FREE_ITEM', 0, '6,7', '17:00:00', '20:00:00', 4),
    ('demo-ember-hotpot', 'Ember Hotpot', 'demo-ember-dining',
     'A lively hotpot room with made-from-scratch broths and dishes for sharing.',
     'Trang Tien Street', 'Hoan Kiem', 'Hanoi', 21.024310, 105.856220,
     'Hotpot', 95000, 450000, 'Crispy mushroom bites', 'Beef and vegetable platter', 'Tomato and herb hotpot',
     'Early dinner savings', 'Save VND 50,000 at early dinner from Monday through Thursday.',
     'DISCOUNT_FIXED', 50000, '1,2,3,4', '17:00:00', '18:30:00', 2),
    ('demo-courtyard-bistro', 'Courtyard Bistro', NULL,
     'A small bistro for seasonal European dishes and relaxed dinners.',
     'Phan Dinh Phung Street', 'Ba Dinh', 'Hanoi', 21.037310, 105.842620,
     'European', 130000, 420000, 'Roasted pumpkin soup', 'Pan-seared sea bass', 'Mushroom and leek risotto',
     'Sunday lunch', 'Save 15% during Sunday lunch.',
     'DISCOUNT_PERCENT', 15, '7', '11:30:00', '14:00:00', 2),
    ('demo-harbor-seafood', 'Harbor Seafood', NULL,
     'A coastal seafood dining room with grilled catch and rice dishes.',
     'Vo Nguyen Giap Street', 'Son Tra', 'Da Nang', 16.065160, 108.246080,
     'Seafood', 120000, 550000, 'Grilled scallops', 'Seafood fried rice', 'Charcoal-grilled prawns',
     'Seafood dinner special', 'Save VND 80,000 at dinner for groups of four or more.',
     'DISCOUNT_FIXED', 80000, '1,2,3,4,5,6,7', '18:00:00', '21:00:00', 4);

START TRANSACTION;

-- Restrict inserts to new slugs so rerunning the script preserves existing records.
DELETE FROM tablehub_demo_restaurant_seed
WHERE EXISTS (
    SELECT 1 FROM restaurant AS existing WHERE existing.slug = tablehub_demo_restaurant_seed.slug
);

-- The fallback owner is a locked placeholder for this catalog data.
SET @tablehub_seed_owner_id = (
    SELECT id FROM `user`
    WHERE email = CONVERT(@tablehub_demo_owner_email USING utf8mb4) COLLATE utf8mb4_unicode_ci
      AND status = 'ACTIVE'
);

INSERT INTO `user` (full_name, email, password_hash, platform_role, status)
SELECT 'TableHub Demo Owner', 'demo-owner@tablehub.example',
       '$2a$12$f86DBreUIC4V34qRuUXK5u8zRzGRkudd/3L5ZQsts5ETZNw5DxY7W', 'USER', 'LOCKED'
WHERE EXISTS (SELECT 1 FROM tablehub_demo_restaurant_seed)
  AND @tablehub_seed_owner_id IS NULL
  AND NOT EXISTS (SELECT 1 FROM `user` WHERE email = 'demo-owner@tablehub.example');

SET @tablehub_seed_owner_id = COALESCE(
    @tablehub_seed_owner_id,
    (SELECT id FROM `user` WHERE email = 'demo-owner@tablehub.example')
);

INSERT INTO brand (owner_id, name, slug, description, status)
SELECT @tablehub_seed_owner_id, sample.name, sample.slug, sample.description, 'ACTIVE'
FROM (
    SELECT 'Lotus Kitchen' AS name, 'demo-lotus-kitchen' AS slug, 'Vietnamese neighborhood restaurants.' AS description
    UNION ALL SELECT 'Ember Dining', 'demo-ember-dining', 'Hotpot and sharing plates.'
) AS sample
WHERE EXISTS (SELECT 1 FROM tablehub_demo_restaurant_seed AS seed WHERE seed.brand_slug = sample.slug)
  AND NOT EXISTS (SELECT 1 FROM brand AS existing WHERE existing.slug = sample.slug);

INSERT INTO restaurant (
    brand_id, name, slug, description, address, district, city, latitude, longitude,
    cuisine_type, price_min, price_max, status, slot_step_minutes, estimated_turn_minutes
)
SELECT brand.id, seed.name, seed.slug, seed.description, seed.address, seed.district, seed.city,
       seed.latitude, seed.longitude, seed.cuisine_type, seed.price_min, seed.price_max, 'ACTIVE', 30, 90
FROM tablehub_demo_restaurant_seed AS seed
LEFT JOIN brand ON brand.slug = seed.brand_slug AND brand.owner_id = @tablehub_seed_owner_id;

INSERT INTO restaurant_member (restaurant_id, user_id, member_role, status)
SELECT restaurant.id, @tablehub_seed_owner_id, 'OWNER', 'ACTIVE'
FROM tablehub_demo_restaurant_seed AS seed
INNER JOIN restaurant ON restaurant.slug = seed.slug;

-- Each restaurant has lunch and dinner shifts every day.
INSERT INTO opening_hour (restaurant_id, day_of_week, shift_name, opens_at, closes_at)
SELECT restaurant.id, weekdays.day_number, shifts.shift_name, shifts.opens_at, shifts.closes_at
FROM tablehub_demo_restaurant_seed AS seed
INNER JOIN restaurant ON restaurant.slug = seed.slug
CROSS JOIN (
    SELECT 1 AS day_number UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4
    UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7
) AS weekdays
CROSS JOIN (
    SELECT 'Lunch' AS shift_name, CAST('11:00:00' AS TIME) AS opens_at, CAST('15:00:00' AS TIME) AS closes_at
    UNION ALL SELECT 'Dinner', CAST('17:00:00' AS TIME), CAST('22:00:00' AS TIME)
) AS shifts;

INSERT INTO dining_table (restaurant_id, area_name, table_code, min_party_size, capacity, is_combinable, pos_x, pos_y)
SELECT restaurant.id, 'Main dining room', layout.table_code, layout.min_party_size, layout.capacity,
       layout.is_combinable, layout.pos_x, layout.pos_y
FROM tablehub_demo_restaurant_seed AS seed
INNER JOIN restaurant ON restaurant.slug = seed.slug
CROSS JOIN (
    SELECT 'T01' AS table_code, 1 AS min_party_size, 2 AS capacity, FALSE AS is_combinable, 40 AS pos_x, 40 AS pos_y
    UNION ALL SELECT 'T02', 2, 4, TRUE, 160, 40
    UNION ALL SELECT 'T03', 2, 4, TRUE, 280, 40
    UNION ALL SELECT 'T04', 4, 8, FALSE, 160, 160
) AS layout;

INSERT INTO menu_category (restaurant_id, name, sort_order, is_active)
SELECT restaurant.id, category.name, category.sort_order, TRUE
FROM tablehub_demo_restaurant_seed AS seed
INNER JOIN restaurant ON restaurant.slug = seed.slug
CROSS JOIN (
    SELECT 'Starters' AS name, 0 AS sort_order
    UNION ALL SELECT 'Main courses', 1
) AS category;

INSERT INTO menu_item (restaurant_id, category_id, name, price, is_signature, is_available_preorder, status)
SELECT restaurant.id, category.id,
       CASE dish.item_number WHEN 1 THEN seed.starter WHEN 2 THEN seed.main_course ELSE seed.signature_dish END,
       CASE dish.item_number WHEN 1 THEN seed.price_min WHEN 2 THEN seed.price_min + 50000 ELSE seed.price_max END,
       dish.item_number = 3, TRUE, 'AVAILABLE'
FROM tablehub_demo_restaurant_seed AS seed
INNER JOIN restaurant ON restaurant.slug = seed.slug
CROSS JOIN (
    SELECT 1 AS item_number, 'Starters' AS category_name
    UNION ALL SELECT 2, 'Main courses'
    UNION ALL SELECT 3, 'Main courses'
) AS dish
INNER JOIN menu_category AS category ON category.restaurant_id = restaurant.id AND category.name = dish.category_name;

INSERT INTO promotion (
    restaurant_id, title, description, promo_type, discount_value, applicable_days,
    start_time, end_time, min_guests, is_active
)
SELECT restaurant.id, seed.offer_title, seed.offer_description, seed.offer_type, seed.offer_value,
       seed.offer_days, seed.offer_starts, seed.offer_ends, seed.offer_min_guests, TRUE
FROM tablehub_demo_restaurant_seed AS seed
INNER JOIN restaurant ON restaurant.slug = seed.slug;

COMMIT;
DROP TEMPORARY TABLE tablehub_demo_restaurant_seed;
SET @tablehub_seed_owner_id = NULL;
