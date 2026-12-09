-- 출퇴근 기록: 알바생이 링크에서 누른 출근·퇴근 시각. 근무는 id 가 아니라 사람·날짜·계획 시작 시각으로 가리키고(계획 시각은 스냅샷),
-- 유니크 키로 두 번 눌러도 한 줄만 생긴다. FK 를 두지 않는다: 근무표를 고치거나 지워도 기록은 남고, 구성원·매장을 지울 때 서비스가 지운다.
CREATE TABLE `attendance` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `store_id` bigint NOT NULL,
  `worker_id` bigint NOT NULL,
  `work_date` date NOT NULL,
  `planned_start` time NOT NULL,
  `planned_end` time NOT NULL,
  `clock_in` datetime(6) DEFAULT NULL,
  `clock_out` datetime(6) DEFAULT NULL,
  `edited_by_owner` bit(1) NOT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_attendance_shift` (`worker_id`,`work_date`,`planned_start`),
  KEY `idx_attendance_store` (`store_id`,`work_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
