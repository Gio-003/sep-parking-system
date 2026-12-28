package com.example.parking_backend.session;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface SessionExtensionRepository extends JpaRepository<SessionExtension, Long> {

    @EntityGraph(attributePaths = {"session", "session.zone"})
    Optional<SessionExtension> findByMerchantOrderId(String merchantOrderId);

    @EntityGraph(attributePaths = {"session"})
    Optional<SessionExtension> findBySessionIdAndStatus(Long sessionId, ExtensionStatus status);

    List<SessionExtension> findBySessionIdOrderByCreatedAtAsc(Long sessionId);

    boolean existsBySessionIdAndStatus(Long sessionId, ExtensionStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @EntityGraph(attributePaths = {"session", "session.zone"})
    @Query("SELECT e FROM SessionExtension e WHERE e.merchantOrderId = :merchantOrderId")
    Optional<SessionExtension> findForUpdate(@Param("merchantOrderId") String merchantOrderId);

    List<SessionExtension> findByStatusAndCreatedAtBefore(ExtensionStatus status, Instant createdBefore);

    /**
     * PENDING → završni status samo ako je red i dalje PENDING. Ponovljen ishod tada ništa ne menja.
     *
     * @return 1 ako je ovaj poziv odlučio, inače 0
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query("""
            UPDATE SessionExtension e
               SET e.status = :to,
                   e.decidedAt = :now
             WHERE e.id = :id
               AND e.status = com.example.parking_backend.session.ExtensionStatus.PENDING
            """)
    int decide(@Param("id") Long id, @Param("to") ExtensionStatus to, @Param("now") Instant now);
}
