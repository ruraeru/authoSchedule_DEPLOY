package com.example.autoschedule.repository;

import com.example.autoschedule.entity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    /** 매장 만들기·지우기를 계정 단위로 줄 세운다(unique(user_id) 가 없어진 뒤의 경쟁 방지). 트랜잭션의 첫 읽기로 부른다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<User> findWithLockById(Long id);
}
