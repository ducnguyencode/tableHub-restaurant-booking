-- ============================================================================
-- TableHub - Flyway V1 Initial Full Schema (24 Tables)
-- Compatible with MySQL 8.x and MariaDB 11.4+ (InnoDB, utf8mb4_unicode_ci)
-- Enforces cross-tenant composite foreign keys, domain CHECK constraints,
-- and production indexes for booking, scheduling, cronjobs, and reconciliation.
-- ============================================================================

-- ============================================================================
-- 1. ACCOUNTS, AUTHENTICATION & DEVICES (K1)
-- ============================================================================

CREATE TABLE `user` (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    full_name VARCHAR(150) NOT NULL,
    email VARCHAR(255) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    phone VARCHAR(20) NULL,
    avatar_url TEXT NULL,
    platform_role VARCHAR(20) NOT NULL DEFAULT 'USER',
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    no_show_count_30d INT NOT NULL DEFAULT 0,
    force_deposit_flag BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT uk_user_email UNIQUE (email),
    CONSTRAINT chk_user_role CHECK (platform_role IN ('USER', 'ADMIN')),
    CONSTRAINT chk_user_status CHECK (status IN ('ACTIVE', 'LOCKED')),
    CONSTRAINT chk_user_no_show_count CHECK (no_show_count_30d >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE refresh_token (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    token_hash VARCHAR(255) NOT NULL,
    device_info VARCHAR(255) NULL,
    revoked BOOLEAN NOT NULL DEFAULT FALSE,
    expires_at DATETIME NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_refresh_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_refresh_token_user FOREIGN KEY (user_id)
        REFERENCES `user`(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE user_device (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    fcm_token VARCHAR(512) NOT NULL,
    platform VARCHAR(20) NOT NULL,
    last_active_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_user_device_fcm_token UNIQUE (fcm_token),
    CONSTRAINT fk_user_device_user FOREIGN KEY (user_id)
        REFERENCES `user`(id) ON DELETE CASCADE,
    CONSTRAINT chk_user_device_platform CHECK (platform IN ('WEB', 'ANDROID', 'IOS'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ============================================================================
-- 2. BRANDS, RESTAURANTS, MENUS & PROMOTIONS (K2)
-- ============================================================================

CREATE TABLE brand (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    name VARCHAR(200) NOT NULL,
    slug VARCHAR(200) NOT NULL,
    logo_url TEXT NULL,
    description TEXT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_brand_slug UNIQUE (slug),
    CONSTRAINT fk_brand_owner FOREIGN KEY (owner_id)
        REFERENCES `user`(id) ON DELETE RESTRICT,
    CONSTRAINT chk_brand_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE restaurant (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    brand_id BIGINT NULL,
    name VARCHAR(200) NOT NULL,
    slug VARCHAR(200) NOT NULL,
    description TEXT NULL,
    address VARCHAR(255) NOT NULL,
    district VARCHAR(100) NULL,
    city VARCHAR(100) NULL,
    latitude DECIMAL(10, 8) NULL,
    longitude DECIMAL(11, 8) NULL,
    phone VARCHAR(20) NULL,
    cuisine_type VARCHAR(100) NULL,
    price_min BIGINT NULL,
    price_max BIGINT NULL,
    slot_step_minutes INT NOT NULL DEFAULT 30,
    estimated_turn_minutes INT NOT NULL DEFAULT 90,
    show_turn_limit_note BOOLEAN NOT NULL DEFAULT FALSE,
    min_advance_minutes INT NOT NULL DEFAULT 30,
    max_advance_days INT NOT NULL DEFAULT 30,
    free_cancel_cutoff_minutes INT NOT NULL DEFAULT 120,
    grace_period_minutes INT NOT NULL DEFAULT 15,
    confirmation_mode VARCHAR(20) NOT NULL DEFAULT 'AUTO',
    deposit_policy VARCHAR(30) NOT NULL DEFAULT 'NONE',
    deposit_min_guests INT NULL,
    deposit_amount_type VARCHAR(30) NULL,
    deposit_value BIGINT NULL,
    bank_code VARCHAR(50) NULL,
    bank_account_no VARCHAR(50) NULL,
    bank_account_name VARCHAR(150) NULL,
    avg_rating DECIMAL(3, 2) NOT NULL DEFAULT 0.00,
    review_count INT NOT NULL DEFAULT 0,
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING_APPROVAL',
    status_reason TEXT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT uk_restaurant_slug UNIQUE (slug),
    CONSTRAINT fk_restaurant_brand FOREIGN KEY (brand_id)
        REFERENCES brand(id) ON DELETE SET NULL,
    CONSTRAINT chk_restaurant_price_min CHECK (price_min IS NULL OR price_min >= 0),
    CONSTRAINT chk_restaurant_price_range CHECK (price_min IS NULL OR price_max IS NULL OR price_max >= price_min),
    CONSTRAINT chk_restaurant_slot_step CHECK (slot_step_minutes IN (15, 30)),
    CONSTRAINT chk_restaurant_turn_minutes CHECK (estimated_turn_minutes > 0),
    CONSTRAINT chk_restaurant_min_advance CHECK (min_advance_minutes >= 0),
    CONSTRAINT chk_restaurant_max_advance CHECK (max_advance_days > 0),
    CONSTRAINT chk_restaurant_cancel_cutoff CHECK (free_cancel_cutoff_minutes >= 0),
    CONSTRAINT chk_restaurant_grace_period CHECK (grace_period_minutes >= 0),
    CONSTRAINT chk_restaurant_confirm_mode CHECK (confirmation_mode IN ('AUTO', 'MANUAL')),
    CONSTRAINT chk_restaurant_deposit_policy CHECK (deposit_policy IN ('NONE', 'LARGE_PARTY', 'ALWAYS', 'PREORDER_ONLY')),
    CONSTRAINT chk_restaurant_deposit_min_guests CHECK (deposit_min_guests IS NULL OR deposit_min_guests > 0),
    CONSTRAINT chk_restaurant_deposit_type CHECK (
        deposit_amount_type IS NULL
        OR deposit_amount_type IN ('FIXED_ORDER', 'PER_GUEST', 'PREORDER_PERCENT')
    ),
    CONSTRAINT chk_restaurant_deposit_value CHECK (deposit_value IS NULL OR deposit_value >= 0),
    CONSTRAINT chk_restaurant_review_count CHECK (review_count >= 0),
    CONSTRAINT chk_restaurant_status CHECK (status IN ('PENDING_APPROVAL', 'ACTIVE', 'REJECTED', 'SUSPENDED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE restaurant_image (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    restaurant_id BIGINT NOT NULL,
    image_url TEXT NOT NULL,
    cloudinary_public_id VARCHAR(255) NULL,
    image_type VARCHAR(20) NOT NULL,
    is_cover BOOLEAN NOT NULL DEFAULT FALSE,
    sort_order INT NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_restaurant_image_restaurant FOREIGN KEY (restaurant_id)
        REFERENCES restaurant(id) ON DELETE CASCADE,
    CONSTRAINT chk_restaurant_image_type CHECK (image_type IN ('COVER', 'SPACE', 'MENU', 'FOOD'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE menu_category (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    restaurant_id BIGINT NOT NULL,
    name VARCHAR(150) NOT NULL,
    sort_order INT NOT NULL DEFAULT 0,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT uk_menu_category_rest_id UNIQUE (restaurant_id, id),
    CONSTRAINT fk_menu_category_restaurant FOREIGN KEY (restaurant_id)
        REFERENCES restaurant(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE menu_item (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    restaurant_id BIGINT NOT NULL,
    category_id BIGINT NOT NULL,
    name VARCHAR(200) NOT NULL,
    description TEXT NULL,
    price BIGINT NOT NULL,
    image_url TEXT NULL,
    is_signature BOOLEAN NOT NULL DEFAULT FALSE,
    is_available_preorder BOOLEAN NOT NULL DEFAULT TRUE,
    status VARCHAR(20) NOT NULL DEFAULT 'AVAILABLE',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_menu_item_restaurant FOREIGN KEY (restaurant_id)
        REFERENCES restaurant(id) ON DELETE CASCADE,
    CONSTRAINT fk_menu_item_category_tenant FOREIGN KEY (restaurant_id, category_id)
        REFERENCES menu_category(restaurant_id, id) ON DELETE RESTRICT,
    CONSTRAINT chk_menu_item_price CHECK (price >= 0),
    CONSTRAINT chk_menu_item_status CHECK (status IN ('AVAILABLE', 'OUT_OF_STOCK', 'HIDDEN'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE promotion (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    restaurant_id BIGINT NOT NULL,
    title VARCHAR(200) NOT NULL,
    description TEXT NULL,
    promo_type VARCHAR(30) NOT NULL,
    discount_value BIGINT NOT NULL DEFAULT 0,
    applicable_days VARCHAR(50) NULL,
    start_time TIME NULL,
    end_time TIME NULL,
    min_guests INT NULL DEFAULT 1,
    valid_from DATE NULL,
    valid_until DATE NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT uk_promotion_rest_id UNIQUE (restaurant_id, id),
    CONSTRAINT fk_promotion_restaurant FOREIGN KEY (restaurant_id)
        REFERENCES restaurant(id) ON DELETE CASCADE,
    CONSTRAINT chk_promotion_type CHECK (promo_type IN ('DISCOUNT_PERCENT', 'DISCOUNT_FIXED', 'FREE_ITEM')),
    CONSTRAINT chk_promotion_discount CHECK (discount_value >= 0),
    CONSTRAINT chk_promotion_min_guests CHECK (min_guests IS NULL OR min_guests >= 1),
    CONSTRAINT chk_promotion_time_range CHECK (start_time IS NULL OR end_time IS NULL OR start_time < end_time),
    CONSTRAINT chk_promotion_date_range CHECK (valid_from IS NULL OR valid_until IS NULL OR valid_from <= valid_until)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ============================================================================
-- 3. OPERATIONS: STAFF, OPENING SHIFTS, SPECIAL SCHEDULES & TABLES (K4)
-- ============================================================================

CREATE TABLE restaurant_member (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    restaurant_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    member_role VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_restaurant_member UNIQUE (restaurant_id, user_id),
    CONSTRAINT fk_member_restaurant FOREIGN KEY (restaurant_id)
        REFERENCES restaurant(id) ON DELETE CASCADE,
    CONSTRAINT fk_member_user FOREIGN KEY (user_id)
        REFERENCES `user`(id) ON DELETE CASCADE,
    CONSTRAINT chk_member_role CHECK (member_role IN ('OWNER', 'STAFF')),
    CONSTRAINT chk_member_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE staff_invitation (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    restaurant_id BIGINT NOT NULL,
    email VARCHAR(255) NOT NULL,
    invited_role VARCHAR(20) NOT NULL,
    token_hash VARCHAR(255) NOT NULL,
    invited_by BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    expires_at DATETIME NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_staff_invitation_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_invitation_restaurant FOREIGN KEY (restaurant_id)
        REFERENCES restaurant(id) ON DELETE CASCADE,
    CONSTRAINT fk_invitation_inviter FOREIGN KEY (invited_by)
        REFERENCES `user`(id) ON DELETE RESTRICT,
    CONSTRAINT chk_invitation_role CHECK (invited_role IN ('OWNER', 'STAFF')),
    CONSTRAINT chk_invitation_status CHECK (status IN ('PENDING', 'ACCEPTED', 'EXPIRED', 'REVOKED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE opening_hour (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    restaurant_id BIGINT NOT NULL,
    day_of_week INT NOT NULL,
    shift_name VARCHAR(100) NULL,
    opens_at TIME NOT NULL,
    closes_at TIME NOT NULL,
    CONSTRAINT fk_opening_hour_restaurant FOREIGN KEY (restaurant_id)
        REFERENCES restaurant(id) ON DELETE CASCADE,
    CONSTRAINT chk_opening_hour_dow CHECK (day_of_week BETWEEN 1 AND 7),
    CONSTRAINT chk_opening_hour_range CHECK (opens_at < closes_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE special_schedule (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    restaurant_id BIGINT NOT NULL,
    specific_date DATE NOT NULL,
    is_closed BOOLEAN NOT NULL DEFAULT FALSE,
    opens_at TIME NULL,
    closes_at TIME NULL,
    force_deposit BOOLEAN NOT NULL DEFAULT FALSE,
    deposit_override_per_guest BIGINT NULL,
    note TEXT NULL,
    CONSTRAINT uk_special_schedule_date UNIQUE (restaurant_id, specific_date),
    CONSTRAINT fk_special_schedule_restaurant FOREIGN KEY (restaurant_id)
        REFERENCES restaurant(id) ON DELETE CASCADE,
    CONSTRAINT chk_special_schedule_hours CHECK (
        is_closed = TRUE
        OR opens_at IS NULL
        OR closes_at IS NULL
        OR opens_at < closes_at
    ),
    CONSTRAINT chk_special_schedule_deposit CHECK (
        deposit_override_per_guest IS NULL
        OR deposit_override_per_guest >= 0
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE dining_table (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    restaurant_id BIGINT NOT NULL,
    area_name VARCHAR(100) NULL,
    table_code VARCHAR(50) NOT NULL,
    min_party_size INT NOT NULL DEFAULT 1,
    capacity INT NOT NULL,
    is_combinable BOOLEAN NOT NULL DEFAULT FALSE,
    pos_x INT NOT NULL DEFAULT 0,
    pos_y INT NOT NULL DEFAULT 0,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT uk_dining_table_code UNIQUE (restaurant_id, table_code),
    CONSTRAINT uk_dining_table_rest_id UNIQUE (restaurant_id, id),
    CONSTRAINT fk_dining_table_restaurant FOREIGN KEY (restaurant_id)
        REFERENCES restaurant(id) ON DELETE CASCADE,
    CONSTRAINT chk_dining_table_min_party CHECK (min_party_size >= 1),
    CONSTRAINT chk_dining_table_capacity CHECK (capacity >= min_party_size)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ============================================================================
-- 4. CORE BOOKING ENGINE, TABLE ALLOCATION, PRE-ORDER & AUDIT HISTORY (K3)
-- ============================================================================

CREATE TABLE reservation (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    booking_code VARCHAR(50) NOT NULL,
    qr_token VARCHAR(255) NOT NULL,
    customer_id BIGINT NULL,
    restaurant_id BIGINT NOT NULL,
    promotion_id BIGINT NULL,
    source VARCHAR(20) NOT NULL,
    contact_name VARCHAR(150) NULL,
    contact_phone VARCHAR(20) NULL,
    guest_count INT NOT NULL,
    starts_at DATETIME NOT NULL,
    ends_at DATETIME NOT NULL,
    status VARCHAR(30) NOT NULL,
    deposit_required_amount BIGINT NOT NULL DEFAULT 0,
    payment_expires_at DATETIME NULL,
    approval_expires_at DATETIME NULL,
    preorder_total_estimate BIGINT NOT NULL DEFAULT 0,
    note TEXT NULL,
    internal_staff_note TEXT NULL,
    checked_in_at DATETIME NULL,
    completed_at DATETIME NULL,
    cancelled_at DATETIME NULL,
    cancel_reason TEXT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT uk_reservation_booking_code UNIQUE (booking_code),
    CONSTRAINT uk_reservation_qr_token UNIQUE (qr_token),
    CONSTRAINT uk_reservation_rest_id UNIQUE (restaurant_id, id),
    CONSTRAINT fk_reservation_customer FOREIGN KEY (customer_id)
        REFERENCES `user`(id) ON DELETE SET NULL,
    CONSTRAINT fk_reservation_restaurant FOREIGN KEY (restaurant_id)
        REFERENCES restaurant(id) ON DELETE RESTRICT,
    CONSTRAINT fk_reservation_promotion_tenant FOREIGN KEY (restaurant_id, promotion_id)
        REFERENCES promotion(restaurant_id, id) ON DELETE RESTRICT,
    CONSTRAINT chk_reservation_source CHECK (source IN ('ONLINE', 'WALK_IN')),
    CONSTRAINT chk_reservation_guests CHECK (guest_count > 0),
    CONSTRAINT chk_reservation_time_range CHECK (starts_at < ends_at),
    CONSTRAINT chk_reservation_deposit CHECK (deposit_required_amount >= 0),
    CONSTRAINT chk_reservation_preorder_total CHECK (preorder_total_estimate >= 0),
    CONSTRAINT chk_reservation_status CHECK (status IN (
        'PENDING_PAYMENT', 'PENDING_APPROVAL', 'CONFIRMED',
        'CHECKED_IN', 'COMPLETED', 'CANCELLED',
        'NO_SHOW', 'EXPIRED', 'REJECTED'
    ))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE waitlist_entry (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    restaurant_id BIGINT NOT NULL,
    queue_number VARCHAR(20) NOT NULL,
    contact_name VARCHAR(150) NOT NULL,
    contact_phone VARCHAR(20) NULL,
    guest_count INT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'WAITING',
    seated_reservation_id BIGINT NULL,
    note TEXT NULL,
    created_by BIGINT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    called_at DATETIME NULL,
    seated_at DATETIME NULL,
    CONSTRAINT uk_waitlist_seated_reservation UNIQUE (seated_reservation_id),
    CONSTRAINT fk_waitlist_restaurant FOREIGN KEY (restaurant_id)
        REFERENCES restaurant(id) ON DELETE CASCADE,
    CONSTRAINT fk_waitlist_reservation FOREIGN KEY (seated_reservation_id)
        REFERENCES reservation(id) ON DELETE SET NULL,
    CONSTRAINT fk_waitlist_creator FOREIGN KEY (created_by)
        REFERENCES `user`(id) ON DELETE SET NULL,
    CONSTRAINT chk_waitlist_guests CHECK (guest_count > 0),
    CONSTRAINT chk_waitlist_status CHECK (status IN ('WAITING', 'CALLED', 'SEATED', 'SKIPPED', 'CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE reservation_table (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    restaurant_id BIGINT NOT NULL,
    reservation_id BIGINT NOT NULL,
    table_id BIGINT NOT NULL,
    assigned_by BIGINT NULL,
    assigned_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_res_table_pair UNIQUE (reservation_id, table_id),
    CONSTRAINT fk_res_table_restaurant FOREIGN KEY (restaurant_id)
        REFERENCES restaurant(id) ON DELETE CASCADE,
    CONSTRAINT fk_res_table_reservation_tenant FOREIGN KEY (restaurant_id, reservation_id)
        REFERENCES reservation(restaurant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_res_table_table_tenant FOREIGN KEY (restaurant_id, table_id)
        REFERENCES dining_table(restaurant_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_res_table_assigner FOREIGN KEY (assigned_by)
        REFERENCES `user`(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE reservation_item (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    reservation_id BIGINT NOT NULL,
    menu_item_id BIGINT NOT NULL,
    item_name_snapshot VARCHAR(200) NOT NULL,
    unit_price_snapshot BIGINT NOT NULL,
    quantity INT NOT NULL,
    item_note TEXT NULL,
    CONSTRAINT fk_res_item_reservation FOREIGN KEY (reservation_id)
        REFERENCES reservation(id) ON DELETE CASCADE,
    CONSTRAINT fk_res_item_menu_item FOREIGN KEY (menu_item_id)
        REFERENCES menu_item(id) ON DELETE RESTRICT,
    CONSTRAINT chk_res_item_unit_price CHECK (unit_price_snapshot >= 0),
    CONSTRAINT chk_res_item_qty CHECK (quantity > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE reservation_status_history (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    reservation_id BIGINT NOT NULL,
    changed_by BIGINT NULL,
    actor_type VARCHAR(20) NOT NULL,
    from_status VARCHAR(30) NULL,
    to_status VARCHAR(30) NOT NULL,
    reason TEXT NULL,
    changed_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_res_history_reservation FOREIGN KEY (reservation_id)
        REFERENCES reservation(id) ON DELETE CASCADE,
    CONSTRAINT fk_res_history_changer FOREIGN KEY (changed_by)
        REFERENCES `user`(id) ON DELETE SET NULL,
    CONSTRAINT chk_res_history_actor CHECK (actor_type IN ('CUSTOMER', 'STAFF', 'OWNER', 'ADMIN', 'SYSTEM'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ============================================================================
-- 5. DEPOSITS, LEDGER, PAYOUTS, VERIFIED REVIEWS (K5) & NOTIFICATIONS (K1)
-- ============================================================================

CREATE TABLE payment_transaction (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    reservation_id BIGINT NOT NULL,
    restaurant_id BIGINT NOT NULL,
    provider VARCHAR(30) NOT NULL,
    transaction_type VARCHAR(30) NOT NULL,
    order_code VARCHAR(100) NOT NULL,
    amount BIGINT NOT NULL,
    status VARCHAR(30) NOT NULL,
    qr_code_payload TEXT NULL,
    checkout_url TEXT NULL,
    provider_txn_id VARCHAR(255) NULL,
    refund_bank_info TEXT NULL,
    paid_at DATETIME NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT uk_payment_txn_order_code UNIQUE (order_code),
    CONSTRAINT fk_payment_txn_restaurant FOREIGN KEY (restaurant_id)
        REFERENCES restaurant(id) ON DELETE RESTRICT,
    CONSTRAINT fk_payment_txn_reservation_tenant FOREIGN KEY (restaurant_id, reservation_id)
        REFERENCES reservation(restaurant_id, id) ON DELETE RESTRICT,
    CONSTRAINT chk_payment_txn_amount CHECK (amount > 0),
    CONSTRAINT chk_payment_txn_provider CHECK (provider IN ('PAYOS', 'VNPAY', 'MANUAL_REFUND')),
    CONSTRAINT chk_payment_txn_type CHECK (transaction_type IN ('DEPOSIT_PAYMENT', 'REFUND')),
    CONSTRAINT chk_payment_txn_status CHECK (status IN (
        'PENDING', 'PAID', 'FAILED', 'CANCELLED',
        'REFUND_PENDING', 'REFUNDED', 'FORFEITED'
    ))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE settlement_payout (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    restaurant_id BIGINT NOT NULL,
    amount BIGINT NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'REQUESTED',
    transfer_proof_url TEXT NULL,
    processed_by BIGINT NULL,
    processed_at DATETIME NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_payout_restaurant FOREIGN KEY (restaurant_id)
        REFERENCES restaurant(id) ON DELETE RESTRICT,
    CONSTRAINT fk_payout_processor FOREIGN KEY (processed_by)
        REFERENCES `user`(id) ON DELETE SET NULL,
    CONSTRAINT chk_payout_amount CHECK (amount > 0),
    CONSTRAINT chk_payout_status CHECK (status IN ('REQUESTED', 'APPROVED_PAID', 'REJECTED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE restaurant_ledger_entry (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    restaurant_id BIGINT NOT NULL,
    reservation_id BIGINT NULL,
    payment_transaction_id BIGINT NULL,
    payout_id BIGINT NULL,
    entry_type VARCHAR(40) NOT NULL,
    amount BIGINT NOT NULL,
    balance_after BIGINT NOT NULL,
    description TEXT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_ledger_restaurant FOREIGN KEY (restaurant_id)
        REFERENCES restaurant(id) ON DELETE RESTRICT,
    CONSTRAINT fk_ledger_reservation FOREIGN KEY (reservation_id)
        REFERENCES reservation(id) ON DELETE SET NULL,
    CONSTRAINT fk_ledger_payment FOREIGN KEY (payment_transaction_id)
        REFERENCES payment_transaction(id) ON DELETE SET NULL,
    CONSTRAINT fk_ledger_payout FOREIGN KEY (payout_id)
        REFERENCES settlement_payout(id) ON DELETE SET NULL,
    CONSTRAINT chk_ledger_entry_type CHECK (entry_type IN (
        'DEPOSIT_RELEASED_COMPLETED', 'DEPOSIT_FORFEITED_NOSHOW',
        'PLATFORM_FEE', 'PAYOUT_WITHDRAWAL'
    ))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE review (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    reservation_id BIGINT NOT NULL,
    restaurant_id BIGINT NOT NULL,
    customer_id BIGINT NOT NULL,
    food_rating INT NOT NULL,
    space_rating INT NOT NULL,
    service_rating INT NOT NULL,
    overall_rating DECIMAL(3, 2) NOT NULL,
    comment TEXT NULL,
    image_urls_json TEXT NULL,
    owner_reply TEXT NULL,
    replied_at DATETIME NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'VISIBLE',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_review_reservation UNIQUE (reservation_id),
    CONSTRAINT fk_review_restaurant FOREIGN KEY (restaurant_id)
        REFERENCES restaurant(id) ON DELETE CASCADE,
    CONSTRAINT fk_review_reservation_tenant FOREIGN KEY (restaurant_id, reservation_id)
        REFERENCES reservation(restaurant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_review_customer FOREIGN KEY (customer_id)
        REFERENCES `user`(id) ON DELETE CASCADE,
    CONSTRAINT chk_review_food CHECK (food_rating BETWEEN 1 AND 5),
    CONSTRAINT chk_review_space CHECK (space_rating BETWEEN 1 AND 5),
    CONSTRAINT chk_review_service CHECK (service_rating BETWEEN 1 AND 5),
    CONSTRAINT chk_review_overall CHECK (overall_rating BETWEEN 1.00 AND 5.00),
    CONSTRAINT chk_review_status CHECK (status IN ('VISIBLE', 'HIDDEN_BY_ADMIN'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE notification (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    recipient_user_id BIGINT NOT NULL,
    restaurant_id BIGINT NULL,
    reservation_id BIGINT NULL,
    type VARCHAR(50) NOT NULL,
    title VARCHAR(255) NOT NULL,
    body TEXT NOT NULL,
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_notification_recipient FOREIGN KEY (recipient_user_id)
        REFERENCES `user`(id) ON DELETE CASCADE,
    CONSTRAINT fk_notification_restaurant FOREIGN KEY (restaurant_id)
        REFERENCES restaurant(id) ON DELETE CASCADE,
    CONSTRAINT fk_notification_reservation FOREIGN KEY (reservation_id)
        REFERENCES reservation(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ============================================================================
-- 6. PERFORMANCE & OPERATIONAL INDEXES
-- ============================================================================

-- Auth & session revocation (E30)
CREATE INDEX idx_refresh_token_user_active
    ON refresh_token (user_id, revoked, expires_at);

-- Restaurant discovery, filtering & geo-proximity
CREATE INDEX idx_restaurant_discovery
    ON restaurant (status, city, district, cuisine_type);
CREATE INDEX idx_restaurant_geo
    ON restaurant (latitude, longitude);

-- Menu & promotions
CREATE INDEX idx_menu_item_restaurant_cat_status
    ON menu_item (restaurant_id, category_id, status);
CREATE INDEX idx_promotion_restaurant_active_dates
    ON promotion (restaurant_id, is_active, valid_from, valid_until);

-- Operations: shifts, staff invitations, tables & waitlist
CREATE INDEX idx_opening_hour_restaurant_dow
    ON opening_hour (restaurant_id, day_of_week, opens_at);
CREATE INDEX idx_staff_invitation_rest_email_status
    ON staff_invitation (restaurant_id, email, status);
CREATE INDEX idx_dining_table_allocation
    ON dining_table (restaurant_id, is_active, capacity, id);
CREATE INDEX idx_waitlist_restaurant_status_created
    ON waitlist_entry (restaurant_id, status, created_at);

-- Core booking engine: active occupancy, cronjobs (E13, E21) & anti-spam (E11)
CREATE INDEX idx_reservation_occupancy
    ON reservation (restaurant_id, status, starts_at, ends_at);
CREATE INDEX idx_reservation_payment_expiry
    ON reservation (status, payment_expires_at);
CREATE INDEX idx_reservation_status_starts
    ON reservation (status, starts_at);
CREATE INDEX idx_reservation_customer_status_starts
    ON reservation (customer_id, status, starts_at);
CREATE INDEX idx_reservation_table_table_res
    ON reservation_table (table_id, reservation_id);

-- Payments, reconciliation ledger, payouts, reviews & notifications
CREATE INDEX idx_payment_txn_reservation_status
    ON payment_transaction (reservation_id, status);
CREATE INDEX idx_ledger_restaurant_created
    ON restaurant_ledger_entry (restaurant_id, created_at);
CREATE INDEX idx_payout_restaurant_status_created
    ON settlement_payout (restaurant_id, status, created_at);
CREATE INDEX idx_review_restaurant_status_created
    ON review (restaurant_id, status, created_at);
CREATE INDEX idx_notification_user_unread
    ON notification (recipient_user_id, is_read, created_at);
