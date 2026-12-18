-- 구성원 공제 방식(NONE | BUSINESS_3_3 | INSURANCE_4). 값을 늘리기 쉽도록 DB ENUM 이 아니라 문자열로 둔다.
ALTER TABLE `workers`
  ADD COLUMN `deduction_type` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'NONE';
