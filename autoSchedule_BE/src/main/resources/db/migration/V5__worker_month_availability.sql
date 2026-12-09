-- 알바생의 달별 가능 파트 표(이번 달만 다른 가능 시간). 그 달에는 worker_availability 대신 이 표만 본다.
-- (요일, 파트) 한 행이 가능한 칸 하나. day_of_week·part_id 가 모두 NULL 인 행은 "그 달 표가 있다"는 표식이다.
-- 구성원을 지울 때는 cascade 로, 파트를 지울 때는 서비스가 먼저 지운다(FK 에 ON DELETE 없음).
CREATE TABLE `worker_month_availability` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `target_month` varchar(7) COLLATE utf8mb4_unicode_ci NOT NULL,
  `day_of_week` enum('FRI','MON','SAT','SUN','THU','TUE','WED') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `part_id` bigint DEFAULT NULL,
  `worker_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_worker_month_availability_worker` (`worker_id`,`target_month`),
  KEY `idx_worker_month_availability_part` (`part_id`),
  CONSTRAINT `fk_worker_month_availability_worker` FOREIGN KEY (`worker_id`) REFERENCES `workers` (`id`),
  CONSTRAINT `fk_worker_month_availability_part` FOREIGN KEY (`part_id`) REFERENCES `parts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
