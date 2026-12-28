package com.example.parking_backend.session;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface SessionExpiryNoticeRepository extends JpaRepository<SessionExpiryNotice, Long> {

    Optional<SessionExpiryNotice> findBySessionIdAndEndAt(Long sessionId, Instant endAt);

    List<SessionExpiryNotice> findBySessionIdOrderByIdAsc(Long sessionId);

    List<SessionExpiryNotice> findByUserIdAndStatus(Long userId, NoticeStatus status);

    /**
     * Otkazuje još neposlata obaveštenja sesije. SENT se ne dira.
     *
     * @return broj otkazanih redova
     */
    @Transactional
    @Modifying(flushAutomatically = true)
    @Query("""
            UPDATE SessionExpiryNotice n
               SET n.status = com.example.parking_backend.session.NoticeStatus.CANCELLED
             WHERE n.session.id = :sessionId
               AND n.status = com.example.parking_backend.session.NoticeStatus.PENDING
            """)
    int cancelPending(@Param("sessionId") Long sessionId);
}
