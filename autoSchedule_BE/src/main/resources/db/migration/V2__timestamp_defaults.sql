-- 가입 시각과 근무표 생성 시각이 저장되지 않고 있었다(엔티티가 DB 기본값에 맡기는데 기본값이 없었다).
-- 이미 있는 행의 NULL 은 알 수 없는 값이라 그대로 둔다.
ALTER TABLE users MODIFY created_at datetime(6) DEFAULT CURRENT_TIMESTAMP(6);
ALTER TABLE schedules
    MODIFY created_at datetime(6) DEFAULT CURRENT_TIMESTAMP(6),
    MODIFY updated_at datetime(6) DEFAULT CURRENT_TIMESTAMP(6);
