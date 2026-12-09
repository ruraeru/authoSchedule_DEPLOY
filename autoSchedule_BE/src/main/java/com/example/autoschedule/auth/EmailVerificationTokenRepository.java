package com.example.autoschedule.auth;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface EmailVerificationTokenRepository extends JpaRepository<EmailVerificationToken, Long> {

    Optional<EmailVerificationToken> findByTokenHash(String tokenHash);

    /**
     * 한 번의 DELETE 문이다(엔티티를 읽어 지우지 않는다): 같은 링크를 동시에 두 번 눌러도 늦은 쪽은 0줄을 지우고 끝난다.
     * clearAutomatically 는 쓰지 않는다: 아직 flush 안 된 사용자 변경(인증 시각, 새 비밀번호)이 버려진다.
     */
    @Modifying
    @Query("delete from EmailVerificationToken t where t.userId = :userId")
    void deleteByUserId(@Param("userId") Long userId);

    @Modifying
    @Query("delete from EmailVerificationToken t where t.expiresAt < :now")
    int deleteExpired(Instant now);
}
