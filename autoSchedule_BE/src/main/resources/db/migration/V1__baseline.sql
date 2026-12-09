-- 2026-12-09 운영 DB 구조(Flyway 도입 시점). 기존 DB 는 baseline 으로 건너뛰고, 빈 DB 에서만 실행된다.
SET FOREIGN_KEY_CHECKS = 0;
CREATE TABLE `parts` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `break_minutes` int DEFAULT NULL,
  `end_time` time NOT NULL,
  `name` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL,
  `required_count` int DEFAULT NULL,
  `start_time` time NOT NULL,
  `store_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `FKgkmu7wcd3x7788ru3vgd7xm9t` (`store_id`),
  CONSTRAINT `FKgkmu7wcd3x7788ru3vgd7xm9t` FOREIGN KEY (`store_id`) REFERENCES `stores` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
CREATE TABLE `password_reset_tokens` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `expires_at` datetime(6) NOT NULL,
  `token_hash` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL,
  `user_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKajre85ybxavf1tt4omkrs5p6g` (`token_hash`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
CREATE TABLE `refresh_token` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `expires_at` datetime(6) NOT NULL,
  `token_hash` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL,
  `user_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKkdj16cltjxdksuyiosdhliveg` (`token_hash`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
CREATE TABLE `schedules` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `ai_comment` text COLLATE utf8mb4_unicode_ci,
  `created_at` datetime(6) DEFAULT NULL,
  `expected_labor_cost` int DEFAULT NULL,
  `generation_type` enum('AI','MANUAL','TEMPLATE') COLLATE utf8mb4_unicode_ci NOT NULL,
  `holiday_pay_target_count` int DEFAULT NULL,
  `priority` enum('COST_SAVING','FAIRNESS') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `status` enum('CONFIRMED','DRAFT') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `target_year_month` varchar(7) COLLATE utf8mb4_unicode_ci NOT NULL,
  `total_work_hours` int DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `weekly_holiday_pay` enum('ALLOW','MINIMIZE') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `store_id` bigint NOT NULL,
  `engine` varchar(10) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `version` bigint NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `FKcx38abdnux1cymqnfq98o9toy` (`store_id`),
  CONSTRAINT `FKcx38abdnux1cymqnfq98o9toy` FOREIGN KEY (`store_id`) REFERENCES `stores` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
CREATE TABLE `shifts` (
  `id` varchar(36) COLLATE utf8mb4_unicode_ci NOT NULL,
  `break_minutes` int DEFAULT NULL,
  `break_start_time` time DEFAULT NULL,
  `end_time` time DEFAULT NULL,
  `start_time` time DEFAULT NULL,
  `status` enum('ANNUAL_LEAVE','DAY_OFF','NORMAL','TENTATIVE') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `work_date` date NOT NULL,
  `part_id` bigint DEFAULT NULL,
  `schedule_id` bigint NOT NULL,
  `worker_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `FKfj1lqixdedwt3onf9dacqpaq4` (`part_id`),
  KEY `FKlccy7f06rgght18teb5ma2slg` (`schedule_id`),
  KEY `FKalr52cno52w71n6xsu4n0x5vu` (`worker_id`),
  CONSTRAINT `FKalr52cno52w71n6xsu4n0x5vu` FOREIGN KEY (`worker_id`) REFERENCES `workers` (`id`),
  CONSTRAINT `FKfj1lqixdedwt3onf9dacqpaq4` FOREIGN KEY (`part_id`) REFERENCES `parts` (`id`),
  CONSTRAINT `FKlccy7f06rgght18teb5ma2slg` FOREIGN KEY (`schedule_id`) REFERENCES `schedules` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
CREATE TABLE `store_demand` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `day_of_week` enum('FRI','MON','SAT','SUN','THU','TUE','WED') COLLATE utf8mb4_unicode_ci NOT NULL,
  `end_time` time NOT NULL,
  `required_count` int NOT NULL,
  `start_time` time NOT NULL,
  `store_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `FK8wyohlutvgkg76omwjprcb49u` (`store_id`),
  CONSTRAINT `FK8wyohlutvgkg76omwjprcb49u` FOREIGN KEY (`store_id`) REFERENCES `stores` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
CREATE TABLE `store_hours` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `close_time` time NOT NULL,
  `day_of_week` enum('FRI','MON','SAT','SUN','THU','TUE','WED') COLLATE utf8mb4_unicode_ci NOT NULL,
  `open_time` time NOT NULL,
  `store_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `FK7aloe0pjnflkhml1l8rgym5s` (`store_id`),
  CONSTRAINT `FK7aloe0pjnflkhml1l8rgym5s` FOREIGN KEY (`store_id`) REFERENCES `stores` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
CREATE TABLE `stores` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `branch` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `minimum_wage` int NOT NULL,
  `name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `scale` enum('OVER_5','UNDER_5') COLLATE utf8mb4_unicode_ci NOT NULL,
  `size_mode` enum('AUTO','OVER_5','UNDER_5') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `user_id` bigint NOT NULL,
  `share_code` varchar(16) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_stores_user` (`user_id`),
  UNIQUE KEY `UKdvfh3jnymwqw2hifibpc9vfe3` (`share_code`),
  CONSTRAINT `FKiw281hibigo41ijsvot42osjj` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
CREATE TABLE `templates` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) DEFAULT NULL,
  `name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `shifts_json` json NOT NULL,
  `store_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `FKnii9ryoveg3x0i7txht762swx` (`store_id`),
  CONSTRAINT `FKnii9ryoveg3x0i7txht762swx` FOREIGN KEY (`store_id`) REFERENCES `stores` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
CREATE TABLE `users` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) DEFAULT NULL,
  `email` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `name` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL,
  `password_hash` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `terms_agreed_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK6dotkott2kjsp8vw4d0m25fb7` (`email`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
CREATE TABLE `worker_availability` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `day_of_week` enum('FRI','MON','SAT','SUN','THU','TUE','WED') COLLATE utf8mb4_unicode_ci NOT NULL,
  `end_time` time DEFAULT NULL,
  `start_time` time DEFAULT NULL,
  `part_id` bigint DEFAULT NULL,
  `worker_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `FKfrm0rfm7wblp4i6tcc89ryh72` (`part_id`),
  KEY `FKda6hwi2gld0ff4bpraxrl8qyc` (`worker_id`),
  CONSTRAINT `FKda6hwi2gld0ff4bpraxrl8qyc` FOREIGN KEY (`worker_id`) REFERENCES `workers` (`id`),
  CONSTRAINT `FKfrm0rfm7wblp4i6tcc89ryh72` FOREIGN KEY (`part_id`) REFERENCES `parts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
CREATE TABLE `worker_days_off` (
  `worker_id` bigint NOT NULL,
  `day_off` date NOT NULL,
  PRIMARY KEY (`worker_id`,`day_off`),
  CONSTRAINT `FK4vlgbyo0njxblo9f4gglxiigh` FOREIGN KEY (`worker_id`) REFERENCES `workers` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
CREATE TABLE `workers` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `contract_weekly_hours` int DEFAULT NULL,
  `employment_type` enum('FULL_TIME','PART_TIME') COLLATE utf8mb4_unicode_ci NOT NULL,
  `hourly_wage` int NOT NULL,
  `max_weekly_hours` int DEFAULT NULL,
  `min_weekly_hours` int DEFAULT NULL,
  `is_minor` bit(1) DEFAULT NULL,
  `name` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL,
  `phone` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `title` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `store_id` bigint NOT NULL,
  `availability_submitted_at` datetime(6) DEFAULT NULL,
  `pin_hash` varchar(72) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `retired_at` date DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FK26et13bqek9iwic6jiio5709g` (`store_id`),
  CONSTRAINT `FK26et13bqek9iwic6jiio5709g` FOREIGN KEY (`store_id`) REFERENCES `stores` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
SET FOREIGN_KEY_CHECKS = 1;
