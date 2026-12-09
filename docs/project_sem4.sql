-- phpMyAdmin SQL Dump
-- version 5.2.1
-- https://www.phpmyadmin.net/
--
-- Host: 127.0.0.1
-- Generation Time: Dec 01, 2026 at 06:56 AM
-- Server version: 12.3.2-MariaDB
-- PHP Version: 8.2.12

SET SQL_MODE = "NO_AUTO_VALUE_ON_ZERO";
START TRANSACTION;
SET time_zone = "+00:00";


/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!40101 SET NAMES utf8mb4 */;

--
-- Database: `project_sem4`
--

-- --------------------------------------------------------

--
-- Table structure for table `brand`
--

CREATE TABLE `brand` (
  `id` bigint(20) NOT NULL,
  `owner_id` bigint(20) NOT NULL,
  `name` varchar(200) NOT NULL,
  `slug` varchar(200) NOT NULL,
  `logo_url` text DEFAULT NULL,
  `description` text DEFAULT NULL,
  `status` varchar(20) NOT NULL DEFAULT 'ACTIVE',
  `created_at` datetime NOT NULL DEFAULT current_timestamp()
) ;

-- --------------------------------------------------------

--
-- Table structure for table `dining_table`
--

CREATE TABLE `dining_table` (
  `id` bigint(20) NOT NULL,
  `restaurant_id` bigint(20) NOT NULL,
  `area_name` varchar(100) DEFAULT NULL,
  `table_code` varchar(50) NOT NULL,
  `min_party_size` int(11) NOT NULL DEFAULT 1,
  `capacity` int(11) NOT NULL,
  `is_combinable` tinyint(1) NOT NULL DEFAULT 0,
  `pos_x` int(11) NOT NULL DEFAULT 0,
  `pos_y` int(11) NOT NULL DEFAULT 0,
  `is_active` tinyint(1) NOT NULL DEFAULT 1
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- --------------------------------------------------------

--
-- Table structure for table `menu_category`
--

CREATE TABLE `menu_category` (
  `id` bigint(20) NOT NULL,
  `restaurant_id` bigint(20) NOT NULL,
  `name` varchar(150) NOT NULL,
  `sort_order` int(11) NOT NULL DEFAULT 0,
  `is_active` tinyint(1) NOT NULL DEFAULT 1
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- --------------------------------------------------------

--
-- Table structure for table `menu_item`
--

CREATE TABLE `menu_item` (
  `id` bigint(20) NOT NULL,
  `restaurant_id` bigint(20) NOT NULL,
  `category_id` bigint(20) NOT NULL,
  `name` varchar(200) NOT NULL,
  `description` text DEFAULT NULL,
  `price` bigint(20) NOT NULL,
  `image_url` text DEFAULT NULL,
  `is_signature` tinyint(1) NOT NULL DEFAULT 0,
  `is_available_preorder` tinyint(1) NOT NULL DEFAULT 1,
  `status` varchar(20) NOT NULL DEFAULT 'AVAILABLE',
  `created_at` datetime NOT NULL DEFAULT current_timestamp()
) ;

-- --------------------------------------------------------

--
-- Table structure for table `notification`
--

CREATE TABLE `notification` (
  `id` bigint(20) NOT NULL,
  `recipient_user_id` bigint(20) NOT NULL,
  `restaurant_id` bigint(20) DEFAULT NULL,
  `reservation_id` bigint(20) DEFAULT NULL,
  `type` varchar(50) NOT NULL,
  `title` varchar(255) NOT NULL,
  `body` text NOT NULL,
  `is_read` tinyint(1) NOT NULL DEFAULT 0,
  `created_at` datetime NOT NULL DEFAULT current_timestamp()
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- --------------------------------------------------------

--
-- Table structure for table `opening_hour`
--

CREATE TABLE `opening_hour` (
  `id` bigint(20) NOT NULL,
  `restaurant_id` bigint(20) NOT NULL,
  `day_of_week` int(11) NOT NULL,
  `shift_name` varchar(100) DEFAULT NULL,
  `opens_at` time NOT NULL,
  `closes_at` time NOT NULL
) ;

-- --------------------------------------------------------

--
-- Table structure for table `payment_transaction`
--

CREATE TABLE `payment_transaction` (
  `id` bigint(20) NOT NULL,
  `reservation_id` bigint(20) NOT NULL,
  `restaurant_id` bigint(20) NOT NULL,
  `provider` varchar(30) NOT NULL,
  `transaction_type` varchar(30) NOT NULL,
  `order_code` varchar(100) NOT NULL,
  `amount` bigint(20) NOT NULL,
  `status` varchar(30) NOT NULL,
  `qr_code_payload` text DEFAULT NULL,
  `checkout_url` text DEFAULT NULL,
  `provider_txn_id` varchar(255) DEFAULT NULL,
  `refund_bank_info` text DEFAULT NULL,
  `paid_at` datetime DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT current_timestamp(),
  `updated_at` datetime NOT NULL DEFAULT current_timestamp() ON UPDATE current_timestamp()
) ;

-- --------------------------------------------------------

--
-- Table structure for table `promotion`
--

CREATE TABLE `promotion` (
  `id` bigint(20) NOT NULL,
  `restaurant_id` bigint(20) NOT NULL,
  `title` varchar(200) NOT NULL,
  `description` text DEFAULT NULL,
  `promo_type` varchar(30) NOT NULL,
  `discount_value` bigint(20) NOT NULL DEFAULT 0,
  `applicable_days` varchar(50) DEFAULT NULL,
  `start_time` time DEFAULT NULL,
  `end_time` time DEFAULT NULL,
  `min_guests` int(11) DEFAULT 1,
  `valid_from` date DEFAULT NULL,
  `valid_until` date DEFAULT NULL,
  `is_active` tinyint(1) NOT NULL DEFAULT 1
) ;

-- --------------------------------------------------------

--
-- Table structure for table `refresh_token`
--

CREATE TABLE `refresh_token` (
  `id` bigint(20) NOT NULL,
  `user_id` bigint(20) NOT NULL,
  `token_hash` varchar(255) NOT NULL,
  `device_info` varchar(255) DEFAULT NULL,
  `revoked` tinyint(1) NOT NULL DEFAULT 0,
  `expires_at` datetime NOT NULL,
  `created_at` datetime NOT NULL DEFAULT current_timestamp()
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- --------------------------------------------------------

--
-- Table structure for table `reservation`
--

CREATE TABLE `reservation` (
  `id` bigint(20) NOT NULL,
  `booking_code` varchar(50) NOT NULL,
  `qr_token` varchar(255) NOT NULL,
  `customer_id` bigint(20) DEFAULT NULL,
  `restaurant_id` bigint(20) NOT NULL,
  `promotion_id` bigint(20) DEFAULT NULL,
  `source` varchar(20) NOT NULL,
  `contact_name` varchar(150) DEFAULT NULL,
  `contact_phone` varchar(20) DEFAULT NULL,
  `guest_count` int(11) NOT NULL,
  `starts_at` datetime NOT NULL,
  `ends_at` datetime NOT NULL,
  `status` varchar(30) NOT NULL,
  `deposit_required_amount` bigint(20) NOT NULL DEFAULT 0,
  `payment_expires_at` datetime DEFAULT NULL,
  `approval_expires_at` datetime DEFAULT NULL,
  `preorder_total_estimate` bigint(20) NOT NULL DEFAULT 0,
  `note` text DEFAULT NULL,
  `internal_staff_note` text DEFAULT NULL,
  `checked_in_at` datetime DEFAULT NULL,
  `completed_at` datetime DEFAULT NULL,
  `cancelled_at` datetime DEFAULT NULL,
  `cancel_reason` text DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT current_timestamp(),
  `updated_at` datetime NOT NULL DEFAULT current_timestamp() ON UPDATE current_timestamp()
) ;

-- --------------------------------------------------------

--
-- Table structure for table `reservation_item`
--

CREATE TABLE `reservation_item` (
  `id` bigint(20) NOT NULL,
  `reservation_id` bigint(20) NOT NULL,
  `menu_item_id` bigint(20) NOT NULL,
  `item_name_snapshot` varchar(200) NOT NULL,
  `unit_price_snapshot` bigint(20) NOT NULL,
  `quantity` int(11) NOT NULL,
  `item_note` text DEFAULT NULL
) ;

-- --------------------------------------------------------

--
-- Table structure for table `reservation_status_history`
--

CREATE TABLE `reservation_status_history` (
  `id` bigint(20) NOT NULL,
  `reservation_id` bigint(20) NOT NULL,
  `changed_by` bigint(20) DEFAULT NULL,
  `actor_type` varchar(20) NOT NULL,
  `from_status` varchar(30) DEFAULT NULL,
  `to_status` varchar(30) NOT NULL,
  `reason` text DEFAULT NULL,
  `changed_at` datetime NOT NULL DEFAULT current_timestamp()
) ;

-- --------------------------------------------------------

--
-- Table structure for table `reservation_table`
--

CREATE TABLE `reservation_table` (
  `id` bigint(20) NOT NULL,
  `restaurant_id` bigint(20) NOT NULL,
  `reservation_id` bigint(20) NOT NULL,
  `table_id` bigint(20) NOT NULL,
  `assigned_by` bigint(20) DEFAULT NULL,
  `assigned_at` datetime NOT NULL DEFAULT current_timestamp()
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- --------------------------------------------------------

--
-- Table structure for table `restaurant`
--

CREATE TABLE `restaurant` (
  `id` bigint(20) NOT NULL,
  `brand_id` bigint(20) DEFAULT NULL,
  `name` varchar(200) NOT NULL,
  `slug` varchar(200) NOT NULL,
  `description` text DEFAULT NULL,
  `address` varchar(255) NOT NULL,
  `district` varchar(100) DEFAULT NULL,
  `city` varchar(100) DEFAULT NULL,
  `latitude` decimal(10,8) DEFAULT NULL,
  `longitude` decimal(11,8) DEFAULT NULL,
  `phone` varchar(20) DEFAULT NULL,
  `cuisine_type` varchar(100) DEFAULT NULL,
  `price_min` bigint(20) DEFAULT NULL,
  `price_max` bigint(20) DEFAULT NULL,
  `slot_step_minutes` int(11) NOT NULL DEFAULT 30,
  `estimated_turn_minutes` int(11) NOT NULL DEFAULT 90,
  `show_turn_limit_note` tinyint(1) NOT NULL DEFAULT 0,
  `min_advance_minutes` int(11) NOT NULL DEFAULT 30,
  `max_advance_days` int(11) NOT NULL DEFAULT 30,
  `free_cancel_cutoff_minutes` int(11) NOT NULL DEFAULT 120,
  `grace_period_minutes` int(11) NOT NULL DEFAULT 15,
  `confirmation_mode` varchar(20) NOT NULL DEFAULT 'AUTO',
  `deposit_policy` varchar(30) NOT NULL DEFAULT 'NONE',
  `deposit_min_guests` int(11) DEFAULT NULL,
  `deposit_amount_type` varchar(30) DEFAULT NULL,
  `deposit_value` bigint(20) DEFAULT NULL,
  `bank_code` varchar(50) DEFAULT NULL,
  `bank_account_no` varchar(50) DEFAULT NULL,
  `bank_account_name` varchar(150) DEFAULT NULL,
  `avg_rating` decimal(3,2) NOT NULL DEFAULT 0.00,
  `review_count` int(11) NOT NULL DEFAULT 0,
  `status` varchar(30) NOT NULL DEFAULT 'PENDING_APPROVAL',
  `status_reason` text DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT current_timestamp(),
  `updated_at` datetime NOT NULL DEFAULT current_timestamp() ON UPDATE current_timestamp()
) ;

-- --------------------------------------------------------

--
-- Table structure for table `restaurant_image`
--

CREATE TABLE `restaurant_image` (
  `id` bigint(20) NOT NULL,
  `restaurant_id` bigint(20) NOT NULL,
  `image_url` text NOT NULL,
  `cloudinary_public_id` varchar(255) DEFAULT NULL,
  `image_type` varchar(20) NOT NULL,
  `is_cover` tinyint(1) NOT NULL DEFAULT 0,
  `sort_order` int(11) NOT NULL DEFAULT 0,
  `created_at` datetime NOT NULL DEFAULT current_timestamp()
) ;

-- --------------------------------------------------------

--
-- Table structure for table `restaurant_ledger_entry`
--

CREATE TABLE `restaurant_ledger_entry` (
  `id` bigint(20) NOT NULL,
  `restaurant_id` bigint(20) NOT NULL,
  `reservation_id` bigint(20) DEFAULT NULL,
  `payment_transaction_id` bigint(20) DEFAULT NULL,
  `payout_id` bigint(20) DEFAULT NULL,
  `entry_type` varchar(40) NOT NULL,
  `amount` bigint(20) NOT NULL,
  `balance_after` bigint(20) NOT NULL,
  `description` text DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT current_timestamp()
) ;

-- --------------------------------------------------------

--
-- Table structure for table `restaurant_member`
--

CREATE TABLE `restaurant_member` (
  `id` bigint(20) NOT NULL,
  `restaurant_id` bigint(20) NOT NULL,
  `user_id` bigint(20) NOT NULL,
  `member_role` varchar(20) NOT NULL,
  `status` varchar(20) NOT NULL DEFAULT 'ACTIVE',
  `created_at` datetime NOT NULL DEFAULT current_timestamp()
) ;

-- --------------------------------------------------------

--
-- Table structure for table `review`
--

CREATE TABLE `review` (
  `id` bigint(20) NOT NULL,
  `reservation_id` bigint(20) NOT NULL,
  `restaurant_id` bigint(20) NOT NULL,
  `customer_id` bigint(20) NOT NULL,
  `food_rating` int(11) NOT NULL,
  `space_rating` int(11) NOT NULL,
  `service_rating` int(11) NOT NULL,
  `overall_rating` decimal(3,2) NOT NULL,
  `comment` text DEFAULT NULL,
  `image_urls_json` text DEFAULT NULL,
  `owner_reply` text DEFAULT NULL,
  `replied_at` datetime DEFAULT NULL,
  `status` varchar(30) NOT NULL DEFAULT 'VISIBLE',
  `created_at` datetime NOT NULL DEFAULT current_timestamp()
) ;

-- --------------------------------------------------------

--
-- Table structure for table `settlement_payout`
--

CREATE TABLE `settlement_payout` (
  `id` bigint(20) NOT NULL,
  `restaurant_id` bigint(20) NOT NULL,
  `amount` bigint(20) NOT NULL,
  `status` varchar(30) NOT NULL DEFAULT 'REQUESTED',
  `transfer_proof_url` text DEFAULT NULL,
  `processed_by` bigint(20) DEFAULT NULL,
  `processed_at` datetime DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT current_timestamp()
) ;

-- --------------------------------------------------------

--
-- Table structure for table `special_schedule`
--

CREATE TABLE `special_schedule` (
  `id` bigint(20) NOT NULL,
  `restaurant_id` bigint(20) NOT NULL,
  `specific_date` date NOT NULL,
  `is_closed` tinyint(1) NOT NULL DEFAULT 0,
  `opens_at` time DEFAULT NULL,
  `closes_at` time DEFAULT NULL,
  `force_deposit` tinyint(1) NOT NULL DEFAULT 0,
  `deposit_override_per_guest` bigint(20) DEFAULT NULL,
  `note` text DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- --------------------------------------------------------

--
-- Table structure for table `staff_invitation`
--

CREATE TABLE `staff_invitation` (
  `id` bigint(20) NOT NULL,
  `restaurant_id` bigint(20) NOT NULL,
  `email` varchar(255) NOT NULL,
  `invited_role` varchar(20) NOT NULL,
  `token_hash` varchar(255) NOT NULL,
  `invited_by` bigint(20) NOT NULL,
  `status` varchar(20) NOT NULL DEFAULT 'PENDING',
  `expires_at` datetime NOT NULL,
  `created_at` datetime NOT NULL DEFAULT current_timestamp()
) ;

-- --------------------------------------------------------

--
-- Table structure for table `user`
--

CREATE TABLE `user` (
  `id` bigint(20) NOT NULL,
  `full_name` varchar(150) NOT NULL,
  `email` varchar(255) NOT NULL,
  `password_hash` varchar(255) NOT NULL,
  `phone` varchar(20) DEFAULT NULL,
  `avatar_url` text DEFAULT NULL,
  `platform_role` varchar(20) NOT NULL DEFAULT 'USER',
  `status` varchar(20) NOT NULL DEFAULT 'ACTIVE',
  `no_show_count_30d` int(11) NOT NULL DEFAULT 0,
  `force_deposit_flag` tinyint(1) NOT NULL DEFAULT 0,
  `created_at` datetime NOT NULL DEFAULT current_timestamp(),
  `updated_at` datetime NOT NULL DEFAULT current_timestamp() ON UPDATE current_timestamp()
) ;

-- --------------------------------------------------------

--
-- Table structure for table `user_device`
--

CREATE TABLE `user_device` (
  `id` bigint(20) NOT NULL,
  `user_id` bigint(20) NOT NULL,
  `fcm_token` varchar(512) NOT NULL,
  `platform` varchar(20) NOT NULL,
  `last_active_at` datetime NOT NULL DEFAULT current_timestamp()
) ;

-- --------------------------------------------------------

--
-- Table structure for table `waitlist_entry`
--

CREATE TABLE `waitlist_entry` (
  `id` bigint(20) NOT NULL,
  `restaurant_id` bigint(20) NOT NULL,
  `queue_number` varchar(20) NOT NULL,
  `contact_name` varchar(150) NOT NULL,
  `contact_phone` varchar(20) DEFAULT NULL,
  `guest_count` int(11) NOT NULL,
  `status` varchar(20) NOT NULL DEFAULT 'WAITING',
  `seated_reservation_id` bigint(20) DEFAULT NULL,
  `note` text DEFAULT NULL,
  `created_by` bigint(20) DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT current_timestamp(),
  `called_at` datetime DEFAULT NULL,
  `seated_at` datetime DEFAULT NULL
) ;

--
-- Indexes for dumped tables
--

--
-- Indexes for table `brand`
--
ALTER TABLE `brand`
  ADD PRIMARY KEY (`id`),
  ADD UNIQUE KEY `slug` (`slug`),
  ADD KEY `fk_brand_owner` (`owner_id`);

--
-- Indexes for table `dining_table`
--
ALTER TABLE `dining_table`
  ADD PRIMARY KEY (`id`),
  ADD UNIQUE KEY `uq_dining_table_code` (`restaurant_id`,`table_code`),
  ADD UNIQUE KEY `uq_dining_table_rest_id` (`restaurant_id`,`id`);

--
-- Indexes for table `menu_category`
--
ALTER TABLE `menu_category`
  ADD PRIMARY KEY (`id`),
  ADD KEY `fk_menu_category_restaurant` (`restaurant_id`);

--
-- Indexes for table `menu_item`
--
ALTER TABLE `menu_item`
  ADD PRIMARY KEY (`id`),
  ADD KEY `fk_menu_item_category` (`category_id`),
  ADD KEY `idx_menu_item_restaurant_cat` (`restaurant_id`,`category_id`);

--
-- Indexes for table `notification`
--
ALTER TABLE `notification`
  ADD PRIMARY KEY (`id`),
  ADD KEY `fk_notification_restaurant` (`restaurant_id`),
  ADD KEY `fk_notification_reservation` (`reservation_id`),
  ADD KEY `idx_notification_user_unread` (`recipient_user_id`,`is_read`,`created_at`);

--
-- Indexes for table `opening_hour`
--
ALTER TABLE `opening_hour`
  ADD PRIMARY KEY (`id`),
  ADD KEY `fk_opening_hour_restaurant` (`restaurant_id`);

--
-- Indexes for table `payment_transaction`
--
ALTER TABLE `payment_transaction`
  ADD PRIMARY KEY (`id`),
  ADD UNIQUE KEY `order_code` (`order_code`),
  ADD KEY `fk_payment_txn_reservation` (`reservation_id`),
  ADD KEY `fk_payment_txn_restaurant` (`restaurant_id`);

--
-- Indexes for table `promotion`
--
ALTER TABLE `promotion`
  ADD PRIMARY KEY (`id`),
  ADD KEY `fk_promotion_restaurant` (`restaurant_id`);

--
-- Indexes for table `refresh_token`
--
ALTER TABLE `refresh_token`
  ADD PRIMARY KEY (`id`),
  ADD UNIQUE KEY `token_hash` (`token_hash`),
  ADD KEY `fk_refresh_token_user` (`user_id`);

--
-- Indexes for table `reservation`
--
ALTER TABLE `reservation`
  ADD PRIMARY KEY (`id`),
  ADD UNIQUE KEY `booking_code` (`booking_code`),
  ADD UNIQUE KEY `qr_token` (`qr_token`),
  ADD UNIQUE KEY `uq_reservation_rest_id` (`restaurant_id`,`id`),
  ADD KEY `fk_reservation_promotion` (`promotion_id`),
  ADD KEY `idx_reservation_restaurant_time` (`restaurant_id`,`starts_at`,`ends_at`,`status`),
  ADD KEY `idx_reservation_customer` (`customer_id`,`created_at`);

--
-- Indexes for table `reservation_item`
--
ALTER TABLE `reservation_item`
  ADD PRIMARY KEY (`id`),
  ADD KEY `fk_res_item_reservation` (`reservation_id`),
  ADD KEY `fk_res_item_menu_item` (`menu_item_id`);

--
-- Indexes for table `reservation_status_history`
--
ALTER TABLE `reservation_status_history`
  ADD PRIMARY KEY (`id`),
  ADD KEY `fk_res_history_reservation` (`reservation_id`),
  ADD KEY `fk_res_history_changer` (`changed_by`);

--
-- Indexes for table `reservation_table`
--
ALTER TABLE `reservation_table`
  ADD PRIMARY KEY (`id`),
  ADD UNIQUE KEY `uq_res_table_pair` (`reservation_id`,`table_id`),
  ADD KEY `fk_res_table_reservation` (`restaurant_id`,`reservation_id`),
  ADD KEY `fk_res_table_table` (`restaurant_id`,`table_id`),
  ADD KEY `fk_res_table_assigner` (`assigned_by`),
  ADD KEY `idx_reservation_table_table` (`table_id`,`reservation_id`);

--
-- Indexes for table `restaurant`
--
ALTER TABLE `restaurant`
  ADD PRIMARY KEY (`id`),
  ADD UNIQUE KEY `slug` (`slug`),
  ADD KEY `fk_restaurant_brand` (`brand_id`),
  ADD KEY `idx_restaurant_city_status` (`city`,`status`);

--
-- Indexes for table `restaurant_image`
--
ALTER TABLE `restaurant_image`
  ADD PRIMARY KEY (`id`),
  ADD KEY `fk_restaurant_image_restaurant` (`restaurant_id`);

--
-- Indexes for table `restaurant_ledger_entry`
--
ALTER TABLE `restaurant_ledger_entry`
  ADD PRIMARY KEY (`id`),
  ADD KEY `fk_ledger_reservation` (`reservation_id`),
  ADD KEY `fk_ledger_payment` (`payment_transaction_id`),
  ADD KEY `fk_ledger_payout` (`payout_id`),
  ADD KEY `idx_ledger_restaurant_created` (`restaurant_id`,`created_at`);

--
-- Indexes for table `restaurant_member`
--
ALTER TABLE `restaurant_member`
  ADD PRIMARY KEY (`id`),
  ADD UNIQUE KEY `uq_restaurant_member` (`restaurant_id`,`user_id`),
  ADD KEY `fk_member_user` (`user_id`);

--
-- Indexes for table `review`
--
ALTER TABLE `review`
  ADD PRIMARY KEY (`id`),
  ADD UNIQUE KEY `reservation_id` (`reservation_id`),
  ADD KEY `fk_review_restaurant` (`restaurant_id`),
  ADD KEY `fk_review_customer` (`customer_id`);

--
-- Indexes for table `settlement_payout`
--
ALTER TABLE `settlement_payout`
  ADD PRIMARY KEY (`id`),
  ADD KEY `fk_payout_restaurant` (`restaurant_id`),
  ADD KEY `fk_payout_processor` (`processed_by`);

--
-- Indexes for table `special_schedule`
--
ALTER TABLE `special_schedule`
  ADD PRIMARY KEY (`id`),
  ADD UNIQUE KEY `uq_special_schedule_date` (`restaurant_id`,`specific_date`);

--
-- Indexes for table `staff_invitation`
--
ALTER TABLE `staff_invitation`
  ADD PRIMARY KEY (`id`),
  ADD UNIQUE KEY `token_hash` (`token_hash`),
  ADD KEY `fk_invitation_restaurant` (`restaurant_id`),
  ADD KEY `fk_invitation_inviter` (`invited_by`);

--
-- Indexes for table `user`
--
ALTER TABLE `user`
  ADD PRIMARY KEY (`id`),
  ADD UNIQUE KEY `email` (`email`);

--
-- Indexes for table `user_device`
--
ALTER TABLE `user_device`
  ADD PRIMARY KEY (`id`),
  ADD UNIQUE KEY `fcm_token` (`fcm_token`),
  ADD KEY `fk_user_device_user` (`user_id`);

--
-- Indexes for table `waitlist_entry`
--
ALTER TABLE `waitlist_entry`
  ADD PRIMARY KEY (`id`),
  ADD UNIQUE KEY `seated_reservation_id` (`seated_reservation_id`),
  ADD KEY `fk_waitlist_creator` (`created_by`),
  ADD KEY `idx_waitlist_restaurant_date` (`restaurant_id`,`status`,`created_at`);

--
-- AUTO_INCREMENT for dumped tables
--

--
-- AUTO_INCREMENT for table `brand`
--
ALTER TABLE `brand`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- AUTO_INCREMENT for table `dining_table`
--
ALTER TABLE `dining_table`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- AUTO_INCREMENT for table `menu_category`
--
ALTER TABLE `menu_category`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- AUTO_INCREMENT for table `menu_item`
--
ALTER TABLE `menu_item`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- AUTO_INCREMENT for table `notification`
--
ALTER TABLE `notification`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- AUTO_INCREMENT for table `opening_hour`
--
ALTER TABLE `opening_hour`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- AUTO_INCREMENT for table `payment_transaction`
--
ALTER TABLE `payment_transaction`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- AUTO_INCREMENT for table `promotion`
--
ALTER TABLE `promotion`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- AUTO_INCREMENT for table `refresh_token`
--
ALTER TABLE `refresh_token`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- AUTO_INCREMENT for table `reservation`
--
ALTER TABLE `reservation`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- AUTO_INCREMENT for table `reservation_item`
--
ALTER TABLE `reservation_item`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- AUTO_INCREMENT for table `reservation_status_history`
--
ALTER TABLE `reservation_status_history`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- AUTO_INCREMENT for table `reservation_table`
--
ALTER TABLE `reservation_table`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- AUTO_INCREMENT for table `restaurant`
--
ALTER TABLE `restaurant`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- AUTO_INCREMENT for table `restaurant_image`
--
ALTER TABLE `restaurant_image`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- AUTO_INCREMENT for table `restaurant_ledger_entry`
--
ALTER TABLE `restaurant_ledger_entry`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- AUTO_INCREMENT for table `restaurant_member`
--
ALTER TABLE `restaurant_member`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- AUTO_INCREMENT for table `review`
--
ALTER TABLE `review`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- AUTO_INCREMENT for table `settlement_payout`
--
ALTER TABLE `settlement_payout`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- AUTO_INCREMENT for table `special_schedule`
--
ALTER TABLE `special_schedule`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- AUTO_INCREMENT for table `staff_invitation`
--
ALTER TABLE `staff_invitation`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- AUTO_INCREMENT for table `user`
--
ALTER TABLE `user`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- AUTO_INCREMENT for table `user_device`
--
ALTER TABLE `user_device`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- AUTO_INCREMENT for table `waitlist_entry`
--
ALTER TABLE `waitlist_entry`
  MODIFY `id` bigint(20) NOT NULL AUTO_INCREMENT;

--
-- Constraints for dumped tables
--

--
-- Constraints for table `brand`
--
ALTER TABLE `brand`
  ADD CONSTRAINT `fk_brand_owner` FOREIGN KEY (`owner_id`) REFERENCES `user` (`id`);

--
-- Constraints for table `dining_table`
--
ALTER TABLE `dining_table`
  ADD CONSTRAINT `fk_dining_table_restaurant` FOREIGN KEY (`restaurant_id`) REFERENCES `restaurant` (`id`) ON DELETE CASCADE;

--
-- Constraints for table `menu_category`
--
ALTER TABLE `menu_category`
  ADD CONSTRAINT `fk_menu_category_restaurant` FOREIGN KEY (`restaurant_id`) REFERENCES `restaurant` (`id`) ON DELETE CASCADE;

--
-- Constraints for table `menu_item`
--
ALTER TABLE `menu_item`
  ADD CONSTRAINT `fk_menu_item_category` FOREIGN KEY (`category_id`) REFERENCES `menu_category` (`id`) ON DELETE CASCADE,
  ADD CONSTRAINT `fk_menu_item_restaurant` FOREIGN KEY (`restaurant_id`) REFERENCES `restaurant` (`id`) ON DELETE CASCADE;

--
-- Constraints for table `notification`
--
ALTER TABLE `notification`
  ADD CONSTRAINT `fk_notification_recipient` FOREIGN KEY (`recipient_user_id`) REFERENCES `user` (`id`) ON DELETE CASCADE,
  ADD CONSTRAINT `fk_notification_reservation` FOREIGN KEY (`reservation_id`) REFERENCES `reservation` (`id`) ON DELETE CASCADE,
  ADD CONSTRAINT `fk_notification_restaurant` FOREIGN KEY (`restaurant_id`) REFERENCES `restaurant` (`id`) ON DELETE CASCADE;

--
-- Constraints for table `opening_hour`
--
ALTER TABLE `opening_hour`
  ADD CONSTRAINT `fk_opening_hour_restaurant` FOREIGN KEY (`restaurant_id`) REFERENCES `restaurant` (`id`) ON DELETE CASCADE;

--
-- Constraints for table `payment_transaction`
--
ALTER TABLE `payment_transaction`
  ADD CONSTRAINT `fk_payment_txn_reservation` FOREIGN KEY (`reservation_id`) REFERENCES `reservation` (`id`),
  ADD CONSTRAINT `fk_payment_txn_restaurant` FOREIGN KEY (`restaurant_id`) REFERENCES `restaurant` (`id`);

--
-- Constraints for table `promotion`
--
ALTER TABLE `promotion`
  ADD CONSTRAINT `fk_promotion_restaurant` FOREIGN KEY (`restaurant_id`) REFERENCES `restaurant` (`id`) ON DELETE CASCADE;

--
-- Constraints for table `refresh_token`
--
ALTER TABLE `refresh_token`
  ADD CONSTRAINT `fk_refresh_token_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`) ON DELETE CASCADE;

--
-- Constraints for table `reservation`
--
ALTER TABLE `reservation`
  ADD CONSTRAINT `fk_reservation_customer` FOREIGN KEY (`customer_id`) REFERENCES `user` (`id`) ON DELETE SET NULL,
  ADD CONSTRAINT `fk_reservation_promotion` FOREIGN KEY (`promotion_id`) REFERENCES `promotion` (`id`) ON DELETE SET NULL,
  ADD CONSTRAINT `fk_reservation_restaurant` FOREIGN KEY (`restaurant_id`) REFERENCES `restaurant` (`id`);

--
-- Constraints for table `reservation_item`
--
ALTER TABLE `reservation_item`
  ADD CONSTRAINT `fk_res_item_menu_item` FOREIGN KEY (`menu_item_id`) REFERENCES `menu_item` (`id`),
  ADD CONSTRAINT `fk_res_item_reservation` FOREIGN KEY (`reservation_id`) REFERENCES `reservation` (`id`) ON DELETE CASCADE;

--
-- Constraints for table `reservation_status_history`
--
ALTER TABLE `reservation_status_history`
  ADD CONSTRAINT `fk_res_history_changer` FOREIGN KEY (`changed_by`) REFERENCES `user` (`id`) ON DELETE SET NULL,
  ADD CONSTRAINT `fk_res_history_reservation` FOREIGN KEY (`reservation_id`) REFERENCES `reservation` (`id`) ON DELETE CASCADE;

--
-- Constraints for table `reservation_table`
--
ALTER TABLE `reservation_table`
  ADD CONSTRAINT `fk_res_table_assigner` FOREIGN KEY (`assigned_by`) REFERENCES `user` (`id`) ON DELETE SET NULL,
  ADD CONSTRAINT `fk_res_table_reservation` FOREIGN KEY (`restaurant_id`,`reservation_id`) REFERENCES `reservation` (`restaurant_id`, `id`) ON DELETE CASCADE,
  ADD CONSTRAINT `fk_res_table_restaurant` FOREIGN KEY (`restaurant_id`) REFERENCES `restaurant` (`id`) ON DELETE CASCADE,
  ADD CONSTRAINT `fk_res_table_table` FOREIGN KEY (`restaurant_id`,`table_id`) REFERENCES `dining_table` (`restaurant_id`, `id`);

--
-- Constraints for table `restaurant`
--
ALTER TABLE `restaurant`
  ADD CONSTRAINT `fk_restaurant_brand` FOREIGN KEY (`brand_id`) REFERENCES `brand` (`id`) ON DELETE SET NULL;

--
-- Constraints for table `restaurant_image`
--
ALTER TABLE `restaurant_image`
  ADD CONSTRAINT `fk_restaurant_image_restaurant` FOREIGN KEY (`restaurant_id`) REFERENCES `restaurant` (`id`) ON DELETE CASCADE;

--
-- Constraints for table `restaurant_ledger_entry`
--
ALTER TABLE `restaurant_ledger_entry`
  ADD CONSTRAINT `fk_ledger_payment` FOREIGN KEY (`payment_transaction_id`) REFERENCES `payment_transaction` (`id`) ON DELETE SET NULL,
  ADD CONSTRAINT `fk_ledger_payout` FOREIGN KEY (`payout_id`) REFERENCES `settlement_payout` (`id`) ON DELETE SET NULL,
  ADD CONSTRAINT `fk_ledger_reservation` FOREIGN KEY (`reservation_id`) REFERENCES `reservation` (`id`) ON DELETE SET NULL,
  ADD CONSTRAINT `fk_ledger_restaurant` FOREIGN KEY (`restaurant_id`) REFERENCES `restaurant` (`id`);

--
-- Constraints for table `restaurant_member`
--
ALTER TABLE `restaurant_member`
  ADD CONSTRAINT `fk_member_restaurant` FOREIGN KEY (`restaurant_id`) REFERENCES `restaurant` (`id`) ON DELETE CASCADE,
  ADD CONSTRAINT `fk_member_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`) ON DELETE CASCADE;

--
-- Constraints for table `review`
--
ALTER TABLE `review`
  ADD CONSTRAINT `fk_review_customer` FOREIGN KEY (`customer_id`) REFERENCES `user` (`id`) ON DELETE CASCADE,
  ADD CONSTRAINT `fk_review_reservation` FOREIGN KEY (`reservation_id`) REFERENCES `reservation` (`id`) ON DELETE CASCADE,
  ADD CONSTRAINT `fk_review_restaurant` FOREIGN KEY (`restaurant_id`) REFERENCES `restaurant` (`id`) ON DELETE CASCADE;

--
-- Constraints for table `settlement_payout`
--
ALTER TABLE `settlement_payout`
  ADD CONSTRAINT `fk_payout_processor` FOREIGN KEY (`processed_by`) REFERENCES `user` (`id`) ON DELETE SET NULL,
  ADD CONSTRAINT `fk_payout_restaurant` FOREIGN KEY (`restaurant_id`) REFERENCES `restaurant` (`id`);

--
-- Constraints for table `special_schedule`
--
ALTER TABLE `special_schedule`
  ADD CONSTRAINT `fk_special_schedule_restaurant` FOREIGN KEY (`restaurant_id`) REFERENCES `restaurant` (`id`) ON DELETE CASCADE;

--
-- Constraints for table `staff_invitation`
--
ALTER TABLE `staff_invitation`
  ADD CONSTRAINT `fk_invitation_inviter` FOREIGN KEY (`invited_by`) REFERENCES `user` (`id`),
  ADD CONSTRAINT `fk_invitation_restaurant` FOREIGN KEY (`restaurant_id`) REFERENCES `restaurant` (`id`) ON DELETE CASCADE;

--
-- Constraints for table `user_device`
--
ALTER TABLE `user_device`
  ADD CONSTRAINT `fk_user_device_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`) ON DELETE CASCADE;

--
-- Constraints for table `waitlist_entry`
--
ALTER TABLE `waitlist_entry`
  ADD CONSTRAINT `fk_waitlist_creator` FOREIGN KEY (`created_by`) REFERENCES `user` (`id`) ON DELETE SET NULL,
  ADD CONSTRAINT `fk_waitlist_reservation` FOREIGN KEY (`seated_reservation_id`) REFERENCES `reservation` (`id`) ON DELETE SET NULL,
  ADD CONSTRAINT `fk_waitlist_restaurant` FOREIGN KEY (`restaurant_id`) REFERENCES `restaurant` (`id`) ON DELETE CASCADE;
COMMIT;

/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
