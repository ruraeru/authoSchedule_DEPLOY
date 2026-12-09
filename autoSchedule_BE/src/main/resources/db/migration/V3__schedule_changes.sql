-- 확정된 근무표를 고쳐 저장했을 때 알바생에게 보여줄 변경 내역. 근무표·구성원을 지울 때 서비스가 먼저 지운다(FK 에 ON DELETE 없음).
CREATE TABLE `schedule_changes` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `changed_at` datetime(6) NOT NULL,
  `kind` varchar(10) COLLATE utf8mb4_unicode_ci NOT NULL,
  `work_date` date NOT NULL,
  `summary` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `schedule_id` bigint NOT NULL,
  `worker_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_schedule_changes_schedule` (`schedule_id`),
  KEY `idx_schedule_changes_worker` (`worker_id`,`changed_at`),
  CONSTRAINT `fk_schedule_changes_schedule` FOREIGN KEY (`schedule_id`) REFERENCES `schedules` (`id`),
  CONSTRAINT `fk_schedule_changes_worker` FOREIGN KEY (`worker_id`) REFERENCES `workers` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
