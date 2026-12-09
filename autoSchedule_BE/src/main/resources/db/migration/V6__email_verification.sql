-- 이메일 인증. email_verified_at 이 NULL 이면 아직 인증하지 않은 계정이다(막지는 않고 화면에 안내만 한다).
-- 이 기능 전에 가입한 계정은 모두 인증된 것으로 둔다: 가입 시각으로, 가입 시각이 없으면(V2 이전 가입) 지금 시각으로 채운다.
ALTER TABLE users ADD COLUMN `email_verified_at` datetime(6) DEFAULT NULL;
UPDATE users SET email_verified_at = COALESCE(created_at, CURRENT_TIMESTAMP(6));
-- 메일로 보낸 인증 링크의 토큰(SHA-256 만 저장). password_reset_tokens 와 같은 모양이고, 탈퇴할 때 서비스가 지운다(FK 없음).
CREATE TABLE `email_verification_tokens` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `expires_at` datetime(6) NOT NULL,
  `token_hash` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL,
  `user_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_email_verification_tokens_hash` (`token_hash`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
