-- INOUT의 처음 테이블 40개 (2026-12-30 기준).
-- 빈 DB에서만 실행된다. 이미 테이블이 있는 DB는 "V1까지 끝난 상태"로 표시만 하고 건너뛴다 (baseline-on-migrate).
-- 한 번 실행된 파일은 고치지 않는다. 바꿀 것이 있으면 V2__설명.sql 처럼 다음 번호로 새 파일을 만든다.

-- 테이블끼리 서로 가리키므로, 만드는 동안만 순서를 따지지 않는다
SET FOREIGN_KEY_CHECKS = 0;

CREATE TABLE `annual_leave` (
  `end_date` date NOT NULL,
  `start_date` date NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `leave_id` bigint NOT NULL AUTO_INCREMENT,
  `processed_at` datetime(6) DEFAULT NULL,
  `processor_id` bigint DEFAULT NULL,
  `store_id` bigint DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `user_id` bigint NOT NULL,
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `hold_reason` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `reason` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `reject_reason` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `type` enum('ANNUAL','HALF_DAY','SICK') COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`leave_id`),
  KEY `FKiq9230capes3i0p7obfpx8rm6` (`processor_id`),
  KEY `FKcjm8ssk52gh8olh40dicp3pu2` (`store_id`),
  KEY `FKt5o6e261sh3an6ycnyib7qg0j` (`user_id`),
  CONSTRAINT `FKcjm8ssk52gh8olh40dicp3pu2` FOREIGN KEY (`store_id`) REFERENCES `store` (`store_id`),
  CONSTRAINT `FKiq9230capes3i0p7obfpx8rm6` FOREIGN KEY (`processor_id`) REFERENCES `user` (`user_id`),
  CONSTRAINT `FKt5o6e261sh3an6ycnyib7qg0j` FOREIGN KEY (`user_id`) REFERENCES `user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `card_charge` (
  `amount` bigint NOT NULL,
  `approved_at` datetime(6) DEFAULT NULL,
  `cancelled_amount` bigint NOT NULL,
  `change_request_id` bigint DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `store_id` bigint NOT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `user_id` bigint NOT NULL,
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `card_number` varchar(30) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `method` varchar(30) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `fail_code` varchar(60) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `order_id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL,
  `payment_key` varchar(200) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `receipt_url` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `fail_message` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_card_charge_order_id` (`order_id`),
  KEY `FKbp8okjvql805np884kxf513v9` (`store_id`),
  KEY `FK7gnxuj1k7bvw6j00ve0quresf` (`user_id`),
  CONSTRAINT `FK7gnxuj1k7bvw6j00ve0quresf` FOREIGN KEY (`user_id`) REFERENCES `user` (`user_id`),
  CONSTRAINT `FKbp8okjvql805np884kxf513v9` FOREIGN KEY (`store_id`) REFERENCES `store` (`store_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `card_charge_cancel` (
  `gateway_attempts` int NOT NULL,
  `amount` bigint NOT NULL,
  `approved_at` datetime(6) DEFAULT NULL,
  `canceled_at` datetime(6) DEFAULT NULL,
  `card_charge_id` bigint NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `deduct_history_id` bigint DEFAULT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `last_attempt_at` datetime(6) DEFAULT NULL,
  `processed_at` datetime(6) DEFAULT NULL,
  `processor_id` bigint DEFAULT NULL,
  `requester_id` bigint NOT NULL,
  `revert_history_id` bigint DEFAULT NULL,
  `store_id` bigint NOT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `fail_code` varchar(60) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `transaction_key` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `reason` varchar(300) COLLATE utf8mb4_unicode_ci NOT NULL,
  `reject_reason` varchar(300) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `fail_message` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `last_attempt_error` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_card_charge_cancel_charge` (`card_charge_id`),
  KEY `idx_card_charge_cancel_status` (`status`),
  KEY `FKr71lq8vii1g82wrbi4kcabhml` (`processor_id`),
  KEY `FKtf40a0x9r5bumjan33x3lbdhg` (`requester_id`),
  KEY `FK9vu23ks291j9m62hwugsslph` (`store_id`),
  CONSTRAINT `FK9vu23ks291j9m62hwugsslph` FOREIGN KEY (`store_id`) REFERENCES `store` (`store_id`),
  CONSTRAINT `FKqr84agncauwofknwo4sox50oc` FOREIGN KEY (`card_charge_id`) REFERENCES `card_charge` (`id`),
  CONSTRAINT `FKr71lq8vii1g82wrbi4kcabhml` FOREIGN KEY (`processor_id`) REFERENCES `user` (`user_id`),
  CONSTRAINT `FKtf40a0x9r5bumjan33x3lbdhg` FOREIGN KEY (`requester_id`) REFERENCES `user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `cart` (
  `cart_id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `user_id` bigint NOT NULL,
  PRIMARY KEY (`cart_id`),
  UNIQUE KEY `UK9emlp6m95v5er2bcqkjsw48he` (`user_id`),
  CONSTRAINT `FKl70asp4l4w0jmbm1tqyofho4o` FOREIGN KEY (`user_id`) REFERENCES `user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `cart_detail` (
  `deleted` bit(1) NOT NULL,
  `quantity` int NOT NULL,
  `cart_detail_id` bigint NOT NULL AUTO_INCREMENT,
  `cart_id` bigint NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `item_id` bigint NOT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`cart_detail_id`),
  KEY `FKrg4yopd2252nwj8bfcgq5f4jp` (`cart_id`),
  KEY `FKo7rfswln8qb0ov09yxu9aeju3` (`item_id`),
  CONSTRAINT `FKo7rfswln8qb0ov09yxu9aeju3` FOREIGN KEY (`item_id`) REFERENCES `item` (`item_id`),
  CONSTRAINT `FKrg4yopd2252nwj8bfcgq5f4jp` FOREIGN KEY (`cart_id`) REFERENCES `cart` (`cart_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `change_request` (
  `requested_by_owner` bit(1) NOT NULL,
  `amount` bigint DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `handled_at` datetime(6) DEFAULT NULL,
  `handled_by` bigint DEFAULT NULL,
  `ref_id` bigint DEFAULT NULL,
  `request_id` bigint NOT NULL AUTO_INCREMENT,
  `requester_id` bigint NOT NULL,
  `return_sent_at` datetime(6) DEFAULT NULL,
  `store_id` bigint NOT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `version` bigint DEFAULT NULL,
  `category` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ref_label` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `return_note` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `title` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `content` varchar(1000) COLLATE utf8mb4_unicode_ci NOT NULL,
  `photo_url` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `response_message` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `handler` enum('HQ','OWNER') COLLATE utf8mb4_unicode_ci NOT NULL,
  `issue_type` enum('DAMAGED','OTHER','SHORTAGE','WRONG_ITEM') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `ref_type` enum('LEAVE','NONE','ORDER','STORE_STOCK') COLLATE utf8mb4_unicode_ci NOT NULL,
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`request_id`),
  KEY `idx_change_request_store_status` (`store_id`,`status`),
  KEY `idx_change_request_requester` (`requester_id`),
  KEY `FKtpsidn587q3mob3t8k8vb4y6a` (`handled_by`),
  CONSTRAINT `FKrsve1o2cx86m5gs123mhtnagr` FOREIGN KEY (`requester_id`) REFERENCES `user` (`user_id`),
  CONSTRAINT `FKskavojv7e9f2ktl2osd3djanh` FOREIGN KEY (`store_id`) REFERENCES `store` (`store_id`),
  CONSTRAINT `FKtpsidn587q3mob3t8k8vb4y6a` FOREIGN KEY (`handled_by`) REFERENCES `user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `change_request_item` (
  `back_to_hq` bit(1) DEFAULT NULL,
  `confirmed_quantity` int DEFAULT NULL,
  `quantity` int NOT NULL,
  `order_detail_id` bigint NOT NULL,
  `request_id` bigint NOT NULL,
  `request_item_id` bigint NOT NULL AUTO_INCREMENT,
  `store_stock_handling` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`request_item_id`),
  UNIQUE KEY `UK9suf01y6d9d1fevertyvqtiat` (`request_id`,`order_detail_id`),
  KEY `FKy185djmcle5f943f8ef0bhef` (`order_detail_id`),
  CONSTRAINT `FKtkahyohqvj4nt7yiqiek456no` FOREIGN KEY (`request_id`) REFERENCES `change_request` (`request_id`),
  CONSTRAINT `FKy185djmcle5f943f8ef0bhef` FOREIGN KEY (`order_detail_id`) REFERENCES `order_detail` (`order_detail_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `change_request_log` (
  `actor_id` bigint NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `log_id` bigint NOT NULL AUTO_INCREMENT,
  `request_id` bigint NOT NULL,
  `message` varchar(500) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`log_id`),
  KEY `FK99d9rnepof0q9ntuku48oobv3` (`actor_id`),
  KEY `FKlom75r110odpm9wp2b9vyd967` (`request_id`),
  CONSTRAINT `FK99d9rnepof0q9ntuku48oobv3` FOREIGN KEY (`actor_id`) REFERENCES `user` (`user_id`),
  CONSTRAINT `FKlom75r110odpm9wp2b9vyd967` FOREIGN KEY (`request_id`) REFERENCES `change_request` (`request_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `change_request_wrong_item` (
  `confirmed_quantity` int DEFAULT NULL,
  `quantity` int NOT NULL,
  `restocked_quantity` int DEFAULT NULL,
  `item_id` bigint NOT NULL,
  `request_id` bigint NOT NULL,
  `wrong_item_id` bigint NOT NULL AUTO_INCREMENT,
  PRIMARY KEY (`wrong_item_id`),
  UNIQUE KEY `UKdt6lus8ww9k46aq9vg7ie1yus` (`request_id`,`item_id`),
  KEY `FKkahujgnattfeftcmitwn0yqxo` (`item_id`),
  CONSTRAINT `FKd0b9pr26tqcuqkimm9kjixl4o` FOREIGN KEY (`request_id`) REFERENCES `change_request` (`request_id`),
  CONSTRAINT `FKkahujgnattfeftcmitwn0yqxo` FOREIGN KEY (`item_id`) REFERENCES `item` (`item_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `charge_request` (
  `amount` bigint DEFAULT NULL,
  `approved_amount` bigint DEFAULT NULL,
  `change_request_id` bigint DEFAULT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `process_date` datetime(6) DEFAULT NULL,
  `processor_id` bigint DEFAULT NULL,
  `request_date` datetime(6) DEFAULT NULL,
  `store_id` bigint DEFAULT NULL,
  `user_id` bigint DEFAULT NULL,
  `adjust_reason` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `reason` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `reject_reason` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `status` enum('APPROVED','PENDING','REJECTED') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FKhej1dcmbjgmjcpfx0bed2mr8d` (`processor_id`),
  KEY `FKm031tuc42ikrs4hvwmq69gfie` (`user_id`),
  KEY `FKinai7qntybom2hxxekykx8sd5` (`store_id`),
  CONSTRAINT `FKhej1dcmbjgmjcpfx0bed2mr8d` FOREIGN KEY (`processor_id`) REFERENCES `user` (`user_id`),
  CONSTRAINT `FKinai7qntybom2hxxekykx8sd5` FOREIGN KEY (`store_id`) REFERENCES `store` (`store_id`),
  CONSTRAINT `FKm031tuc42ikrs4hvwmq69gfie` FOREIGN KEY (`user_id`) REFERENCES `user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `delivery` (
  `expected_date` date DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `delivered_at` datetime(6) DEFAULT NULL,
  `delivery_id` bigint NOT NULL AUTO_INCREMENT,
  `order_id` bigint NOT NULL,
  `received_at` datetime(6) DEFAULT NULL,
  `received_by` bigint DEFAULT NULL,
  `resend_shipped_at` datetime(6) DEFAULT NULL,
  `shipped_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `version` bigint DEFAULT NULL,
  `receiver_phone` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `carrier` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `receiver_name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `tracking_number` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `destination_address` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `status` enum('COMPLETED','READY','SHIPPING') COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`delivery_id`),
  UNIQUE KEY `UK3bdrbd2jcybaaa5rxkj4s7vlk` (`order_id`),
  UNIQUE KEY `UKcfp5smv4gs9srljhd0bdug73r` (`tracking_number`),
  KEY `FKhw8wtc540u7vxirsgjbf2k9my` (`received_by`),
  CONSTRAINT `FK8oo77nn8o82xu2wsg3pdeogp3` FOREIGN KEY (`order_id`) REFERENCES `order_request` (`order_id`),
  CONSTRAINT `FKhw8wtc540u7vxirsgjbf2k9my` FOREIGN KEY (`received_by`) REFERENCES `user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `deposit_account` (
  `balance` bigint DEFAULT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `store_id` bigint DEFAULT NULL,
  `user_id` bigint DEFAULT NULL,
  `version` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK5uxg5qj5x6oe4b1tnqxbjii0n` (`store_id`),
  UNIQUE KEY `UKsbdc1ddq4pi4a89p40ecwqpli` (`user_id`),
  CONSTRAINT `FKafx6o6lsdkfldctykehp0b77b` FOREIGN KEY (`user_id`) REFERENCES `user` (`user_id`),
  CONSTRAINT `FKgj6a731qyhsc6bfhyb9f4mpon` FOREIGN KEY (`store_id`) REFERENCES `store` (`store_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `deposit_history` (
  `amount` bigint NOT NULL,
  `balance_after` bigint DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `deposit_account_id` bigint NOT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `processed_by` bigint NOT NULL,
  `related_order_id` bigint DEFAULT NULL,
  `requested_by` bigint DEFAULT NULL,
  `source_id` bigint DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `source_type` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `type` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `admin_memo` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `description` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`id`),
  KEY `FKct7ij20n7ut4j92prlg3yjru7` (`deposit_account_id`),
  CONSTRAINT `FKct7ij20n7ut4j92prlg3yjru7` FOREIGN KEY (`deposit_account_id`) REFERENCES `deposit_account` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `email_verification` (
  `send_count` int NOT NULL,
  `wrong_count` int NOT NULL,
  `email_verification_id` bigint NOT NULL AUTO_INCREMENT,
  `sent_at` datetime(6) NOT NULL,
  `verified_at` datetime(6) DEFAULT NULL,
  `window_started_at` datetime(6) NOT NULL,
  `code_hash` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `token_hash` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `email` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`email_verification_id`),
  UNIQUE KEY `UKrp5nfrbn3mjdq2lhd01nu7ne8` (`email`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `inquiries` (
  `is_read` bit(1) NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `inquiry_id` bigint NOT NULL AUTO_INCREMENT,
  `updated_at` datetime(6) DEFAULT NULL,
  `user_id` bigint NOT NULL,
  `ai_category` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `title` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ai_draft_answer` text COLLATE utf8mb4_unicode_ci,
  `original_file_name` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `saved_file_path` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `content` text COLLATE utf8mb4_unicode_ci NOT NULL,
  `target_type` enum('ADMIN','OWNER') COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`inquiry_id`),
  KEY `FK7uqb198bbmbcgvftlfjwh3c65` (`user_id`),
  CONSTRAINT `FK7uqb198bbmbcgvftlfjwh3c65` FOREIGN KEY (`user_id`) REFERENCES `user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `inquiry_comments` (
  `is_answer` bit(1) DEFAULT NULL,
  `comment_id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) DEFAULT NULL,
  `inquiry_id` bigint NOT NULL,
  `parent_id` bigint DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `user_id` bigint NOT NULL,
  `content` text COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`comment_id`),
  KEY `FK6qjrbjm2blfvctyp6lt3qdgar` (`user_id`),
  KEY `FK4meonecc0kioqy2arsl9rbtk6` (`inquiry_id`),
  KEY `FKkp57psl5vf4t32lxgi7in1snu` (`parent_id`),
  CONSTRAINT `FK4meonecc0kioqy2arsl9rbtk6` FOREIGN KEY (`inquiry_id`) REFERENCES `inquiries` (`inquiry_id`),
  CONSTRAINT `FK6qjrbjm2blfvctyp6lt3qdgar` FOREIGN KEY (`user_id`) REFERENCES `user` (`user_id`),
  CONSTRAINT `FKkp57psl5vf4t32lxgi7in1snu` FOREIGN KEY (`parent_id`) REFERENCES `inquiry_comments` (`comment_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `item` (
  `average_cost` decimal(19,4) DEFAULT NULL,
  `category_id` int NOT NULL,
  `current_stock` int NOT NULL,
  `deleted` bit(1) NOT NULL,
  `min_stock_level` int NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `deleted_at` datetime(6) DEFAULT NULL,
  `factory_id` bigint DEFAULT NULL,
  `item_id` bigint NOT NULL AUTO_INCREMENT,
  `unit_price` bigint NOT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `vendor_id` bigint DEFAULT NULL,
  `version` bigint DEFAULT NULL,
  `name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `unit_description` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `image_url` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `description` text COLLATE utf8mb4_unicode_ci,
  PRIMARY KEY (`item_id`),
  UNIQUE KEY `UKlcsp6a1tpwb8tfywqhrsm2uvg` (`name`),
  KEY `FK1rysna9so6qhvewuv59vest5f` (`category_id`),
  KEY `FK4iw36we1ww6629cp2nw4rud5q` (`factory_id`),
  KEY `FKsx3e4orr16c98r26obqorcny3` (`vendor_id`),
  CONSTRAINT `FK1rysna9so6qhvewuv59vest5f` FOREIGN KEY (`category_id`) REFERENCES `item_category` (`category_id`),
  CONSTRAINT `FK4iw36we1ww6629cp2nw4rud5q` FOREIGN KEY (`factory_id`) REFERENCES `vendor` (`vendor_id`),
  CONSTRAINT `FKsx3e4orr16c98r26obqorcny3` FOREIGN KEY (`vendor_id`) REFERENCES `vendor` (`vendor_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `item_backup_vendor` (
  `item_id` bigint NOT NULL,
  `vendor_id` bigint NOT NULL,
  PRIMARY KEY (`item_id`,`vendor_id`),
  KEY `FKqg35fpeyfgcqee1b7thbgmyrm` (`vendor_id`),
  CONSTRAINT `FKqfndmiioqbs4n9rwh8is736d3` FOREIGN KEY (`item_id`) REFERENCES `item` (`item_id`),
  CONSTRAINT `FKqg35fpeyfgcqee1b7thbgmyrm` FOREIGN KEY (`vendor_id`) REFERENCES `vendor` (`vendor_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `item_category` (
  `category_id` int NOT NULL AUTO_INCREMENT,
  `name` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`category_id`),
  UNIQUE KEY `UKptp2vsy48po6d9fl9ma80xula` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `item_supply_cost` (
  `created_at` datetime(6) DEFAULT NULL,
  `item_id` bigint NOT NULL,
  `item_supply_cost_id` bigint NOT NULL AUTO_INCREMENT,
  `unit_cost` bigint NOT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `vendor_id` bigint NOT NULL,
  PRIMARY KEY (`item_supply_cost_id`),
  UNIQUE KEY `uk_item_supply_cost` (`item_id`,`vendor_id`),
  KEY `FK2ased2g7rdx9gh8bi2q36ob98` (`vendor_id`),
  CONSTRAINT `FK2ased2g7rdx9gh8bi2q36ob98` FOREIGN KEY (`vendor_id`) REFERENCES `vendor` (`vendor_id`),
  CONSTRAINT `FKf8ofsnjx6cgrvj46pum2vts61` FOREIGN KEY (`item_id`) REFERENCES `item` (`item_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `leave_draft` (
  `end_date` date NOT NULL,
  `start_date` date NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `updated_at` datetime(6) DEFAULT NULL,
  `user_id` bigint NOT NULL,
  `type` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `reason` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FKrnauba2uco4eqp37ep97mxuqv` (`user_id`),
  CONSTRAINT `FKrnauba2uco4eqp37ep97mxuqv` FOREIGN KEY (`user_id`) REFERENCES `user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `notification` (
  `is_read` bit(1) NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `notification_id` bigint NOT NULL AUTO_INCREMENT,
  `read_at` datetime(6) DEFAULT NULL,
  `recipient_id` bigint NOT NULL,
  `type` varchar(40) COLLATE utf8mb4_unicode_ci NOT NULL,
  `title` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `link_url` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `message` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`notification_id`),
  KEY `idx_notification_recipient` (`recipient_id`,`is_read`,`notification_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `order_detail` (
  `damaged_quantity` int DEFAULT NULL,
  `expiry_date` date DEFAULT NULL,
  `is_ai_suggested` bit(1) NOT NULL,
  `received_quantity` int DEFAULT NULL,
  `refunded_quantity` int DEFAULT NULL,
  `request_quantity` int NOT NULL,
  `resend_pending_quantity` int DEFAULT NULL,
  `resent_quantity` int DEFAULT NULL,
  `returned_quantity` int DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  `item_id` bigint NOT NULL,
  `item_price_snapshot` bigint NOT NULL,
  `order_detail_id` bigint NOT NULL AUTO_INCREMENT,
  `order_id` bigint DEFAULT NULL,
  `shipped_at` datetime(6) DEFAULT NULL,
  `unit_cost` bigint DEFAULT NULL,
  `lot_no` varchar(40) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `line_note` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `process_reason` varchar(200) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `ai_reason` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `status` enum('APPROVED','DELAYED','REJECTED','WAITING') COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`order_detail_id`),
  KEY `FK4dtqbi7ilse9x730y087wagm2` (`item_id`),
  KEY `FKqdp6tjipcq4s96icw55viux2q` (`order_id`),
  CONSTRAINT `FK4dtqbi7ilse9x730y087wagm2` FOREIGN KEY (`item_id`) REFERENCES `item` (`item_id`),
  CONSTRAINT `FKqdp6tjipcq4s96icw55viux2q` FOREIGN KEY (`order_id`) REFERENCES `order_request` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `order_request` (
  `allow_partial_inbound` bit(1) DEFAULT NULL,
  `delivery_due_date` date DEFAULT NULL,
  `desired_inbound_date` date DEFAULT NULL,
  `order_id` bigint NOT NULL AUTO_INCREMENT,
  `process_date` datetime(6) DEFAULT NULL,
  `process_user_id` bigint DEFAULT NULL,
  `production_shipped_at` datetime(6) DEFAULT NULL,
  `production_started_at` datetime(6) DEFAULT NULL,
  `request_date` datetime(6) DEFAULT NULL,
  `request_user_id` bigint NOT NULL,
  `supplier_replied_at` datetime(6) DEFAULT NULL,
  `total_price` bigint DEFAULT NULL,
  `vendor_id` bigint DEFAULT NULL,
  `inbound_purpose` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `order_type` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `production_stage` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `supplier_reply` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `receiver_phone` varchar(30) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `receiver_name` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `destination_address` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `memo` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `reject_reason` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `status` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`order_id`),
  KEY `FKoc5ymvhvi63q1q6l8tiewama4` (`process_user_id`),
  KEY `FKm6fg43nkfgn04lka3gyt9wdpf` (`request_user_id`),
  KEY `FKbt3q1n3yptvwloxtniryw39o0` (`vendor_id`),
  CONSTRAINT `FKbt3q1n3yptvwloxtniryw39o0` FOREIGN KEY (`vendor_id`) REFERENCES `vendor` (`vendor_id`),
  CONSTRAINT `FKm6fg43nkfgn04lka3gyt9wdpf` FOREIGN KEY (`request_user_id`) REFERENCES `user` (`user_id`),
  CONSTRAINT `FKoc5ymvhvi63q1q6l8tiewama4` FOREIGN KEY (`process_user_id`) REFERENCES `user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `push_subscription` (
  `created_at` datetime(6) NOT NULL,
  `push_subscription_id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL,
  `auth` varchar(40) COLLATE utf8mb4_unicode_ci NOT NULL,
  `p256dh` varchar(120) COLLATE utf8mb4_unicode_ci NOT NULL,
  `endpoint` varchar(700) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`push_subscription_id`),
  UNIQUE KEY `UKqtek2d9716ho69tovncusqi88` (`endpoint`),
  KEY `idx_push_subscription_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `refresh_token` (
  `expires_at` datetime(6) NOT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint DEFAULT NULL,
  `token` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKf95ixxe7pa48ryn1awmh2evt7` (`user_id`),
  CONSTRAINT `FKfgk1klcib7i15utalmcqo7krt` FOREIGN KEY (`user_id`) REFERENCES `user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `role` (
  `role_id` bigint NOT NULL AUTO_INCREMENT,
  `role_name` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`role_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `stock_count_line` (
  `ai_confident` bit(1) DEFAULT NULL,
  `ai_counted_qty` int DEFAULT NULL,
  `applied_diff` int DEFAULT NULL,
  `corrected_from_qty` int DEFAULT NULL,
  `counted_qty` int DEFAULT NULL,
  `line_no` int NOT NULL,
  `min_stock_level` int NOT NULL,
  `system_qty` int NOT NULL,
  `corrected_at` datetime(6) DEFAULT NULL,
  `corrected_by` bigint DEFAULT NULL,
  `item_id` bigint NOT NULL,
  `last_count_history_id` bigint DEFAULT NULL,
  `line_id` bigint NOT NULL AUTO_INCREMENT,
  `sheet_id` bigint NOT NULL,
  `store_stock_id` bigint NOT NULL,
  `location` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `reason` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `item_name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `unit_description` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`line_id`),
  UNIQUE KEY `UKd0feh6pwp3vahyklciordmamp` (`sheet_id`,`line_no`),
  KEY `FKenlwd52lcudln74q7oqb2m5gy` (`corrected_by`),
  KEY `FK9lbxrybjyax4es2vj3lupc23u` (`store_stock_id`),
  CONSTRAINT `FK9lbxrybjyax4es2vj3lupc23u` FOREIGN KEY (`store_stock_id`) REFERENCES `store_stock` (`store_stock_id`),
  CONSTRAINT `FKenlwd52lcudln74q7oqb2m5gy` FOREIGN KEY (`corrected_by`) REFERENCES `user` (`user_id`),
  CONSTRAINT `FKq17v7vektp3pc14hvt9p4uvvu` FOREIGN KEY (`sheet_id`) REFERENCES `stock_count_sheet` (`sheet_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `stock_count_sheet` (
  `full_count` bit(1) NOT NULL,
  `sheet_code_matched` bit(1) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `created_by` bigint DEFAULT NULL,
  `reviewed_at` datetime(6) DEFAULT NULL,
  `reviewed_by` bigint DEFAULT NULL,
  `scanned_at` datetime(6) DEFAULT NULL,
  `sheet_id` bigint NOT NULL AUTO_INCREMENT,
  `store_id` bigint NOT NULL,
  `submitted_at` datetime(6) DEFAULT NULL,
  `submitted_by` bigint DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `version` bigint DEFAULT NULL,
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `sheet_code` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `photo_url` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `reject_reason` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `receipt_source` enum('AI_SCAN','ATTACHED') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`sheet_id`),
  UNIQUE KEY `UK52nd2gfc82lxkcwcfxwngnuv3` (`sheet_code`),
  KEY `FKmp8k8vhcsjgr9i6fodyg9jquo` (`created_by`),
  KEY `FKt75jrj5nfsxtshs87hki1n29k` (`reviewed_by`),
  KEY `FKk3c7tp87gof0jiesrvp8ivh0v` (`store_id`),
  KEY `FKc35c4pv7m6xs9ncxedwki1aof` (`submitted_by`),
  CONSTRAINT `FKc35c4pv7m6xs9ncxedwki1aof` FOREIGN KEY (`submitted_by`) REFERENCES `user` (`user_id`),
  CONSTRAINT `FKk3c7tp87gof0jiesrvp8ivh0v` FOREIGN KEY (`store_id`) REFERENCES `store` (`store_id`),
  CONSTRAINT `FKmp8k8vhcsjgr9i6fodyg9jquo` FOREIGN KEY (`created_by`) REFERENCES `user` (`user_id`),
  CONSTRAINT `FKt75jrj5nfsxtshs87hki1n29k` FOREIGN KEY (`reviewed_by`) REFERENCES `user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `stock_receiving_history` (
  `expiry_date` date DEFAULT NULL,
  `receiving_quantity` int DEFAULT NULL,
  `result_stock` int NOT NULL,
  `history_id` bigint NOT NULL AUTO_INCREMENT,
  `item_id` bigint NOT NULL,
  `process_date` datetime(6) DEFAULT NULL,
  `unit_cost` bigint DEFAULT NULL,
  `user_id` bigint NOT NULL,
  `lot_no` varchar(40) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `memo` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`history_id`),
  KEY `FKgqac5p8j2f0em0s6rt0ferxh` (`item_id`),
  KEY `FKaxdnqea14vitq48u79e0ji6nx` (`user_id`),
  CONSTRAINT `FKaxdnqea14vitq48u79e0ji6nx` FOREIGN KEY (`user_id`) REFERENCES `user` (`user_id`),
  CONSTRAINT `FKgqac5p8j2f0em0s6rt0ferxh` FOREIGN KEY (`item_id`) REFERENCES `item` (`item_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `stock_usage_history` (
  `result_stock` int NOT NULL,
  `usage_quantity` int DEFAULT NULL,
  `history_id` bigint NOT NULL AUTO_INCREMENT,
  `item_id` bigint NOT NULL,
  `usage_date` datetime(6) DEFAULT NULL,
  `user_id` bigint NOT NULL,
  `memo` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`history_id`),
  KEY `FKta9afl03x2f615lvsx8twk5y` (`item_id`),
  KEY `FK30hpail5jldsusoto1rva8htg` (`user_id`),
  CONSTRAINT `FK30hpail5jldsusoto1rva8htg` FOREIGN KEY (`user_id`) REFERENCES `user` (`user_id`),
  CONSTRAINT `FKta9afl03x2f615lvsx8twk5y` FOREIGN KEY (`item_id`) REFERENCES `item` (`item_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `store` (
  `store_id` bigint NOT NULL AUTO_INCREMENT,
  `address` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `name` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `phone` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`store_id`),
  UNIQUE KEY `UKd0p5ly1cv6guij7sq1mbnr8ec` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `store_stock` (
  `min_stock_level` int NOT NULL,
  `quantity` int NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `item_id` bigint NOT NULL,
  `store_id` bigint NOT NULL,
  `store_stock_id` bigint NOT NULL AUTO_INCREMENT,
  `updated_at` datetime(6) DEFAULT NULL,
  `version` bigint DEFAULT NULL,
  `location` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`store_stock_id`),
  UNIQUE KEY `UK2efplqx4ull9qy2wc2m77uf9u` (`store_id`,`item_id`),
  KEY `FK2gr2enwvqslcefylyrex49bgx` (`item_id`),
  CONSTRAINT `FK2gr2enwvqslcefylyrex49bgx` FOREIGN KEY (`item_id`) REFERENCES `item` (`item_id`),
  CONSTRAINT `FKbofk87b024gbpdaal1n55ked0` FOREIGN KEY (`store_id`) REFERENCES `store` (`store_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `store_stock_history` (
  `change_qty` int NOT NULL,
  `result_qty` int NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `history_id` bigint NOT NULL AUTO_INCREMENT,
  `store_stock_id` bigint NOT NULL,
  `user_id` bigint NOT NULL,
  `memo` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `type` enum('ADJUST','COUNT','RECEIVE','USE') COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`history_id`),
  KEY `idx_store_stock_history_stock_date` (`store_stock_id`,`created_at`),
  KEY `FK1st1j0keyltnhblf76kjca2l9` (`user_id`),
  CONSTRAINT `FK1st1j0keyltnhblf76kjca2l9` FOREIGN KEY (`user_id`) REFERENCES `user` (`user_id`),
  CONSTRAINT `FKf5empc1uguj1b2mky04j569sy` FOREIGN KEY (`store_stock_id`) REFERENCES `store_stock` (`store_stock_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `user` (
  `birthday` date NOT NULL,
  `deleted` bit(1) NOT NULL,
  `deposit_used_date` date DEFAULT NULL,
  `hire_date` date DEFAULT NULL,
  `is_locked` bit(1) NOT NULL,
  `login_fail_count` int NOT NULL,
  `password_reset_yn` bit(1) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `daily_deposit_limit` bigint DEFAULT NULL,
  `locked_at` datetime(6) DEFAULT NULL,
  `password_reset_limit` datetime(6) DEFAULT NULL,
  `privacy_agreed_at` datetime(6) DEFAULT NULL,
  `requested_store_id` bigint DEFAULT NULL,
  `store_id` bigint DEFAULT NULL,
  `today_used_deposit` bigint NOT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `user_id` bigint NOT NULL AUTO_INCREMENT,
  `requested_role` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `provider` varchar(30) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `provider_id` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `email` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `name` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `password` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `password_reset_key` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `phone` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `profile_image_url` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`user_id`),
  UNIQUE KEY `UKob8kqyqqgmefl0aco34akdtpe` (`email`),
  KEY `FKfv6yxf0s6vkubs4pxer63vgou` (`requested_store_id`),
  KEY `FK1k3x2kt9pxcmon8jhquv31qe4` (`store_id`),
  CONSTRAINT `FK1k3x2kt9pxcmon8jhquv31qe4` FOREIGN KEY (`store_id`) REFERENCES `store` (`store_id`),
  CONSTRAINT `FKfv6yxf0s6vkubs4pxer63vgou` FOREIGN KEY (`requested_store_id`) REFERENCES `store` (`store_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `user_role` (
  `role_id` bigint NOT NULL,
  `user_id` bigint NOT NULL,
  PRIMARY KEY (`role_id`,`user_id`),
  KEY `FK859n2jvi8ivhui0rl0esws6o` (`user_id`),
  CONSTRAINT `FK859n2jvi8ivhui0rl0esws6o` FOREIGN KEY (`user_id`) REFERENCES `user` (`user_id`),
  CONSTRAINT `FKa68196081fvovjhkek5m97n3y` FOREIGN KEY (`role_id`) REFERENCES `role` (`role_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `vendor` (
  `lead_time_days` int NOT NULL,
  `resume_date` date DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `paused_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `vendor_id` bigint NOT NULL AUTO_INCREMENT,
  `vendor_type` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `phone` varchar(30) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `name` varchar(60) COLLATE utf8mb4_unicode_ci NOT NULL,
  `pause_reason` varchar(200) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`vendor_id`),
  UNIQUE KEY `UK3jan1ysimytixrk7tfo94ybqi` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `work_contract` (
  `accident_insurance` bit(1) NOT NULL,
  `employment_insurance` bit(1) NOT NULL,
  `end_date` date DEFAULT NULL,
  `health_insurance` bit(1) NOT NULL,
  `national_pension` bit(1) NOT NULL,
  `pay_day` int DEFAULT NULL,
  `revision` int NOT NULL,
  `sent` bit(1) NOT NULL,
  `start_date` date DEFAULT NULL,
  `worker_birthday` date DEFAULT NULL,
  `bonus` bigint DEFAULT NULL,
  `completed_at` datetime(6) DEFAULT NULL,
  `contract_id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) DEFAULT NULL,
  `owner_id` bigint DEFAULT NULL,
  `owner_signed_at` datetime(6) DEFAULT NULL,
  `previous_id` bigint DEFAULT NULL,
  `store_id` bigint NOT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `version` bigint DEFAULT NULL,
  `wage` bigint DEFAULT NULL,
  `worker_id` bigint NOT NULL,
  `worker_signed_at` datetime(6) DEFAULT NULL,
  `wage_type` varchar(10) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `weekly_holiday` varchar(10) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `bank_name` varchar(30) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `account_holder` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `duty` varchar(200) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `other_pay` varchar(200) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `worker_address` varchar(200) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `workplace` varchar(200) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `extra_terms` varchar(1000) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `account_number` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `owner_name` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `store_address` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `store_name` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `store_phone` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `worker_name` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `worker_phone` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `owner_signature` mediumtext COLLATE utf8mb4_unicode_ci,
  `worker_signature` mediumtext COLLATE utf8mb4_unicode_ci,
  PRIMARY KEY (`contract_id`),
  KEY `idx_work_contract_worker` (`worker_id`,`status`),
  KEY `idx_work_contract_store` (`store_id`,`status`),
  KEY `FK3h33e1lyq030dppo4j03xd88x` (`owner_id`),
  KEY `FKg41wqqx3u7iipot3h9uifqhw7` (`previous_id`),
  CONSTRAINT `FK3h33e1lyq030dppo4j03xd88x` FOREIGN KEY (`owner_id`) REFERENCES `user` (`user_id`),
  CONSTRAINT `FKg41wqqx3u7iipot3h9uifqhw7` FOREIGN KEY (`previous_id`) REFERENCES `work_contract` (`contract_id`),
  CONSTRAINT `FKn3udbhj3d7ps00mm3rfyy94lf` FOREIGN KEY (`worker_id`) REFERENCES `user` (`user_id`),
  CONSTRAINT `FKtc9c2vv3r4oxsf9a1yjbw47qf` FOREIGN KEY (`store_id`) REFERENCES `store` (`store_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `work_contract_log` (
  `actor_id` bigint NOT NULL,
  `contract_id` bigint NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `log_id` bigint NOT NULL AUTO_INCREMENT,
  `actor_role` varchar(10) COLLATE utf8mb4_unicode_ci NOT NULL,
  `action` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `reason` varchar(200) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `actor_name` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `changes` mediumtext COLLATE utf8mb4_unicode_ci,
  PRIMARY KEY (`log_id`),
  KEY `FK947ile77jeucuq7238x7cs07h` (`actor_id`),
  KEY `FKnjcq51ijsae4y6xim5xnguy7m` (`contract_id`),
  CONSTRAINT `FK947ile77jeucuq7238x7cs07h` FOREIGN KEY (`actor_id`) REFERENCES `user` (`user_id`),
  CONSTRAINT `FKnjcq51ijsae4y6xim5xnguy7m` FOREIGN KEY (`contract_id`) REFERENCES `work_contract` (`contract_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `work_contract_shift` (
  `break_minutes` int DEFAULT NULL,
  `end_time` time(6) DEFAULT NULL,
  `shift_order` int NOT NULL,
  `start_time` time(6) DEFAULT NULL,
  `contract_id` bigint NOT NULL,
  `work_day` varchar(10) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`shift_order`,`contract_id`),
  KEY `FK7bbverynha7o3lbboh6tve90u` (`contract_id`),
  CONSTRAINT `FK7bbverynha7o3lbboh6tve90u` FOREIGN KEY (`contract_id`) REFERENCES `work_contract` (`contract_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

SET FOREIGN_KEY_CHECKS = 1;
