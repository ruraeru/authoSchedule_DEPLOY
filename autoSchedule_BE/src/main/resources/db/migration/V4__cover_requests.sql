-- 대타 요청: 알바생이 확정된 자기 근무를 빼 달라고 낸 요청. 근무는 id 가 아니라 사람·날짜·시각 스냅샷으로 가리킨다.
-- FK 를 두지 않는다: 근무표·근무·구성원·매장을 지우거나 고쳐도 막히지 않고, 맞는 근무가 없어진 요청은 서비스가 CLOSED 로 닫는다.
CREATE TABLE `cover_requests` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `store_id` bigint NOT NULL,
  `worker_id` bigint NOT NULL,
  `work_date` date NOT NULL,
  `start_time` time NOT NULL,
  `end_time` time NOT NULL,
  `summary` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `reason` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `status` varchar(10) COLLATE utf8mb4_unicode_ci NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `resolved_at` datetime(6) DEFAULT NULL,
  `version` bigint NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `idx_cover_requests_store` (`store_id`,`status`),
  KEY `idx_cover_requests_worker` (`worker_id`,`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
