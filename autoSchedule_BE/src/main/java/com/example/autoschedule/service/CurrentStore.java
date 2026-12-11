package com.example.autoschedule.service;

import com.example.autoschedule.entity.Store;
import com.example.autoschedule.exception.ApiException;
import com.example.autoschedule.repository.StoreRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Optional;

/**
 * 이 요청이 다루는 매장을 정하는 단 한 곳. 사장님 API 는 모두 여기로 매장을 얻는다(직접 user→store 조회 금지).
 * X-Store-Id 헤더가 있으면 그 id 이면서 로그인한 사용자의 매장만 돌려주고, 아니면 404 다(다른 매장으로 넘어가지 않는다:
 * 엉뚱한 매장에 쓰게 된다). 헤더가 없으면 가장 먼저 만든 매장(id 가 가장 작은 것)이다: 매장이 하나인 계정의 예전 동작 그대로다.
 * 헤더는 자격 증명이 아니다. 소유는 언제나 인증된 userId 로 확인한다.
 * 헤더는 요청 스레드에서만 읽힌다. 다른 스레드로 넘기는 작업은 매장 id 를 직접 들고 가야 한다
 * (쓰기용 findLocked 는 요청 밖에서 부르면 IllegalStateException 이다).
 */
@Component
@RequiredArgsConstructor
public class CurrentStore {

    public static final String HEADER = "X-Store-Id";
    /** 프론트(api/index.ts)가 이 문장으로 "고른 매장이 없어졌다"를 알아본다. 바꾸면 양쪽을 같이 바꾼다. */
    public static final String NOT_FOUND = "선택한 매장을 찾을 수 없습니다.";

    private final StoreRepository storeRepository;

    /** 헤더가 없고 매장도 아직 없는 새 사용자만 빈 값이다. 헤더가 틀리면 404 를 던진다. */
    public Optional<Store> find(Long userId) {
        Long id = requestedId();
        if (id == null) return storeRepository.findFirstByUserIdOrderByIdAsc(userId);
        return Optional.of(storeRepository.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound(NOT_FOUND)));
    }

    /**
     * 같은 매장을 행 잠금으로 읽는다(같은 달 DRAFT 교체를 줄 세운다). 트랜잭션의 첫 읽기여야 한다:
     * 잠금 없는 읽기가 앞서면 REPEATABLE READ 스냅샷이 잠금을 기다리기 전에 정해져 앞 요청의 결과를 못 본다.
     */
    public Optional<Store> findLocked(Long userId) {
        // 요청 밖(다른 스레드)에서는 헤더를 읽을 수 없다. 조용히 첫 매장에 쓰지 않고 멈춘다
        if (RequestContextHolder.getRequestAttributes() == null) {
            throw new IllegalStateException("CurrentStore.findLocked must run on a request thread");
        }
        Long id = requestedId();
        if (id == null) return storeRepository.findFirstWithLockByUserIdOrderByIdAsc(userId);
        return Optional.of(storeRepository.findWithLockByIdAndUserId(id, userId)
                .orElseThrow(() -> ApiException.notFound(NOT_FOUND)));
    }

    /** 요청 밖(백그라운드 작업)에서 쓴다: 요청 때 정한 매장 id 를 들고 와서 같은 잠금으로 읽는다. 소유는 여기서도 userId 로 확인한다. */
    public Optional<Store> findLockedById(Long storeId, Long userId) {
        return storeRepository.findWithLockByIdAndUserId(storeId, userId);
    }

    /** 헤더가 없으면 null, 숫자가 아니면 400. */
    private static Long requestedId() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs)) return null;
        String raw = attrs.getRequest().getHeader(HEADER);
        if (raw == null) return null;
        try {
            return Long.valueOf(raw.trim());
        } catch (NumberFormatException e) {
            throw ApiException.badRequest("매장 정보가 올바르지 않습니다.");
        }
    }
}
