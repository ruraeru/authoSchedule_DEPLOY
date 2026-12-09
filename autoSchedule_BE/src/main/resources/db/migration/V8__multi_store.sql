-- 매장 여러 개: 사용자당 매장 1개 제한(unique)을 풀고 일반 인덱스로 바꾼다.
-- FK stores.user_id -> users.id (FKiw281hibigo41ijsvot42osjj) 가 user_id 인덱스를 필요로 하므로
-- 새 인덱스를 먼저 만들고 나서 unique 인덱스를 지운다(한 ALTER 안에서 같이 처리된다).
ALTER TABLE `stores`
  ADD INDEX `idx_stores_user` (`user_id`),
  DROP INDEX `uk_stores_user`;
