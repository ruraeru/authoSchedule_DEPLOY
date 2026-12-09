package com.example.autoschedule.repository;

import com.example.autoschedule.entity.Worker;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface WorkerRepository extends JpaRepository<Worker, Long> {

    List<Worker> findByStoreIdOrderById(Long storeId);

    Optional<Worker> findByIdAndStoreId(Long id, Long storeId);

    long countByStoreId(Long storeId);

    /** 재직 중인 구성원만: 새 배치, 사업장 규모, 알바생 링크 */
    List<Worker> findByStoreIdAndRetiredAtIsNullOrderById(Long storeId);

    long countByStoreIdAndRetiredAtIsNull(Long storeId);
}