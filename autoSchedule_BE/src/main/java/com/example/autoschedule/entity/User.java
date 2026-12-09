package com.example.autoschedule.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/** users */
@Entity
@Table(name = "users")
@Getter
@Setter
@NoArgsConstructor
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 50)
    private String name;

    @Column(nullable = false, unique = true, length = 100)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    /** 이용약관·개인정보 처리방침에 동의한 시각. 동의 절차가 생기기 전에 가입한 계정은 null */
    @Column(name = "terms_agreed_at")
    private LocalDateTime termsAgreedAt;

    /** 메일의 인증 링크를 누른 시각. null 이면 아직 인증하지 않았다(로그인과 사용은 막지 않는다) */
    @Column(name = "email_verified_at")
    private LocalDateTime emailVerifiedAt;

    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;
}