#!/bin/sh
# 계정별 사용 기록을 표로 보여준다(읽기만 한다). 프로젝트 루트에서: sh scripts/usage.sh
# 한 계정에 매장이 여러 개면 한 줄에 합친다(매장수, 매장 이름 목록, 숫자는 그 계정의 모든 매장 합).
# 무료 공개 기간에 "2주 연속 쓰는 매장"을 세는 용도. 최근 활동 = 근무표 수정, 알바생 제출, 로그인 중 가장 늦은 시각.
# 2000-01-01 은 기록이 없다는 뜻이다(2026-12-09 이전 가입·근무표는 시각이 저장되지 않았다).
# shortcut: 마지막 로그인은 남아 있는 리프레시 토큰(만료 14일 전)으로 추정한다. 로그아웃하면 사라진다. 정확히 보려면 로그인 시각 컬럼을 추가한다.
set -e
cd "$(dirname "$0")/.."
docker compose exec -T db sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" --table --default-character-set=utf8mb4 autoschedule 2>/dev/null' <<'SQL'
SELECT
  u.email                                                        AS 계정,
  IFNULL(DATE(u.created_at), '기록 없음')                        AS 가입일,
  (SELECT COUNT(*) FROM stores s WHERE s.user_id = u.id)         AS 매장수,
  (SELECT GROUP_CONCAT(s.name ORDER BY s.id SEPARATOR ', ') FROM stores s WHERE s.user_id = u.id) AS 매장,
  (SELECT COUNT(*) FROM workers w WHERE w.store_id IN (SELECT id FROM stores WHERE user_id = u.id) AND w.retired_at IS NULL)                       AS 구성원,
  (SELECT COUNT(*) FROM workers w WHERE w.store_id IN (SELECT id FROM stores WHERE user_id = u.id) AND w.pin_hash IS NOT NULL)                      AS 링크접속,
  (SELECT COUNT(*) FROM workers w WHERE w.store_id IN (SELECT id FROM stores WHERE user_id = u.id) AND w.availability_submitted_at IS NOT NULL)     AS 가능시간제출,
  (SELECT COUNT(*) FROM schedules c WHERE c.store_id IN (SELECT id FROM stores WHERE user_id = u.id))                                               AS 근무표,
  (SELECT COUNT(*) FROM schedules c WHERE c.store_id IN (SELECT id FROM stores WHERE user_id = u.id) AND c.status = 'CONFIRMED')                    AS 확정,
  (SELECT COUNT(*) FROM schedules c WHERE c.store_id IN (SELECT id FROM stores WHERE user_id = u.id) AND c.generation_type = 'AI')                  AS 자동생성,
  DATE(GREATEST(
    COALESCE((SELECT MAX(c.updated_at) FROM schedules c WHERE c.store_id IN (SELECT id FROM stores WHERE user_id = u.id)), '2000-01-01'),
    COALESCE((SELECT MAX(w.availability_submitted_at) FROM workers w WHERE w.store_id IN (SELECT id FROM stores WHERE user_id = u.id)), '2000-01-01'),
    COALESCE((SELECT MAX(t.expires_at) - INTERVAL 14 DAY FROM refresh_token t WHERE t.user_id = u.id), '2000-01-01'),
    COALESCE(u.created_at, '2000-01-01')))                       AS 최근활동,
  DATEDIFF(CURDATE(), DATE(GREATEST(
    COALESCE((SELECT MAX(c.updated_at) FROM schedules c WHERE c.store_id IN (SELECT id FROM stores WHERE user_id = u.id)), '2000-01-01'),
    COALESCE((SELECT MAX(w.availability_submitted_at) FROM workers w WHERE w.store_id IN (SELECT id FROM stores WHERE user_id = u.id)), '2000-01-01'),
    COALESCE((SELECT MAX(t.expires_at) - INTERVAL 14 DAY FROM refresh_token t WHERE t.user_id = u.id), '2000-01-01'),
    COALESCE(u.created_at, '2000-01-01'))))                      AS 며칠전
FROM users u
ORDER BY 최근활동 DESC, u.id;

SELECT
  (SELECT COUNT(*) FROM users)                                                       AS 계정수,
  (SELECT COUNT(*) FROM users WHERE created_at >= NOW() - INTERVAL 7 DAY)            AS 최근7일가입,
  (SELECT COUNT(DISTINCT store_id) FROM schedules WHERE updated_at >= NOW() - INTERVAL 14 DAY) AS 최근14일근무표수정매장,
  (SELECT COUNT(DISTINCT store_id) FROM schedules WHERE status = 'CONFIRMED')        AS 확정해본매장,
  (SELECT COUNT(DISTINCT store_id) FROM workers WHERE availability_submitted_at IS NOT NULL) AS 알바생제출받은매장;
SQL
