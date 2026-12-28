package com.example.parking_backend.session;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface SessionExpiryNoticeRepository extends JpaRepository<SessionExpiryNotice, Long> {

    Optional<SessionExpiryNotice> findBySessionIdAndEndAt(Long sessionId, Instant endAt);

    List<SessionExpiryNotice> findBySessionIdOrderByIdAsc(Long sessionId);

    List<SessionExpiryNotice> findByUserIdAndStatus(Long userId, NoticeStatus status);

    @EntityGraph(attributePaths = {"session", "session.vehicle", "session.zone", "user"})
    @Query("SELECT n FROM SessionExpiryNotice n WHERE n.id = :id")
    Optional<SessionExpiryNotice> findWithDetailsById(@Param("id") Long id);

    /**
     * PENDING redovi spremni za slanje, zaključani sa SELECT … FOR UPDATE SKIP LOCKED
     * (lock timeout -2 je Hibernate-ov SKIP_LOCKED). Druga instanca ih preskače umesto da čeka.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("""
            SELECT n FROM SessionExpiryNotice n
             WHERE n.status = com.example.parking_backend.session.NoticeStatus.PENDING
               AND n.scheduledAt <= :now
               AND n.endAt > :now
               AND (n.lockedUntil IS NULL OR n.lockedUntil < :now)
             ORDER BY n.scheduledAt, n.id
            """)
    List<SessionExpiryNotice> lockDue(@Param("now") Instant now, Pageable page);

    /**
     * Otkazuje još neposlata obaveštenja sesije. SENT se ne dira.
     *
     * @return broj otkazanih redova
     */
    @Transactional
    @Modifying(flushAutomatically = true)
    @Query("""
            UPDATE SessionExpiryNotice n
               SET n.status = com.example.parking_backend.session.NoticeStatus.CANCELLED,
                   n.lockedUntil = NULL,
                   n.lockedBy = NULL
             WHERE n.session.id = :sessionId
               AND n.status = com.example.parking_backend.session.NoticeStatus.PENDING
            """)
    int cancelPending(@Param("sessionId") Long sessionId);

    /** PENDING čiji je {@code endAt} već prošao: posle kraja se ne šalje. */
    @Transactional
    @Modifying(flushAutomatically = true)
    @Query("""
            UPDATE SessionExpiryNotice n
               SET n.status = com.example.parking_backend.session.NoticeStatus.CANCELLED,
                   n.lockedUntil = NULL,
                   n.lockedBy = NULL
             WHERE n.status = com.example.parking_backend.session.NoticeStatus.PENDING
               AND n.endAt <= :now
            """)
    int cancelExpired(@Param("now") Instant now);

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE SessionExpiryNotice n
               SET n.status = com.example.parking_backend.session.NoticeStatus.SENT,
                   n.sentAt = :now,
                   n.lockedUntil = NULL,
                   n.lockedBy = NULL
             WHERE n.id = :id
               AND n.status = com.example.parking_backend.session.NoticeStatus.PENDING
               AND n.lockedBy = :instanceId
            """)
    int markSent(@Param("id") Long id, @Param("instanceId") String instanceId, @Param("now") Instant now);

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE SessionExpiryNotice n
               SET n.status = com.example.parking_backend.session.NoticeStatus.CANCELLED,
                   n.lockedUntil = NULL,
                   n.lockedBy = NULL
             WHERE n.id = :id
               AND n.status = com.example.parking_backend.session.NoticeStatus.PENDING
               AND n.lockedBy = :instanceId
            """)
    int cancelOwned(@Param("id") Long id, @Param("instanceId") String instanceId);

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE SessionExpiryNotice n
               SET n.lockedUntil = NULL,
                   n.lockedBy = NULL
             WHERE n.id = :id
               AND n.status = com.example.parking_backend.session.NoticeStatus.PENDING
               AND n.lockedBy = :instanceId
            """)
    int releaseOwned(@Param("id") Long id, @Param("instanceId") String instanceId);
}
