package com.example.parking_backend.session;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SessionExtensionRepository extends JpaRepository<SessionExtension, Long> {

    Optional<SessionExtension> findByMerchantOrderId(String merchantOrderId);

    Optional<SessionExtension> findBySessionIdAndStatus(Long sessionId, ExtensionStatus status);

    List<SessionExtension> findBySessionIdOrderByCreatedAtAsc(Long sessionId);

    boolean existsBySessionIdAndStatus(Long sessionId, ExtensionStatus status);
}
