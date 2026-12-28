package com.example.parking_backend.session;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ParkingSessionRepository extends JpaRepository<ParkingSession, Long> {

    @EntityGraph(attributePaths = {"vehicle", "zone"})
    List<ParkingSession> findByUserIdAndStatusOrderByEndAtAsc(Long userId, SessionStatus status);

    @EntityGraph(attributePaths = {"vehicle", "zone"})
    List<ParkingSession> findByUserIdOrderByStartAtDesc(Long userId, Pageable page);

    @EntityGraph(attributePaths = {"vehicle", "zone", "initialOrder"})
    Optional<ParkingSession> findByIdAndUserId(Long id, Long userId);

    /** Zaključava sesiju dok se upisuje novo produženje, da provere i insert idu redom. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM ParkingSession s WHERE s.id = :id")
    Optional<ParkingSession> findForUpdate(@Param("id") Long id);

    /**
     * Produženje se primenjuje samo ako je {@code endAt} i dalje {@code baseEndAt}: inače je
     * sesija u međuvremenu promenjena i produženje ide u refundaciju (slučaj 6).
     *
     * @return 1 ako je ovaj poziv pomerio kraj, inače 0
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query("""
            UPDATE ParkingSession s
               SET s.endAt = :newEndAt,
                   s.extensionCount = s.extensionCount + 1,
                   s.amountPaid = s.amountPaid + :amount,
                   s.status = com.example.parking_backend.session.SessionStatus.ACTIVE,
                   s.version = s.version + 1
             WHERE s.id = :id
               AND s.endAt = :baseEndAt
            """)
    int applyExtension(@Param("id") Long id, @Param("baseEndAt") Instant baseEndAt,
                       @Param("newEndAt") Instant newEndAt, @Param("amount") BigDecimal amount);

    /** Aktivna sesija vozila čiji kraj još nije prošao (job za istek može da kasni do 30 s). */
    @Query("""
            SELECT s FROM ParkingSession s
             WHERE s.vehicle.id = :vehicleId
               AND s.status = com.example.parking_backend.session.SessionStatus.ACTIVE
               AND s.endAt > :now
            """)
    List<ParkingSession> findRunningForVehicle(@Param("vehicleId") Long vehicleId, @Param("now") Instant now);

    @Query("""
            SELECT s.id FROM ParkingSession s
             WHERE s.status = com.example.parking_backend.session.SessionStatus.ACTIVE
               AND s.endAt <= :now
             ORDER BY s.endAt
            """)
    List<Long> findDueForExpiry(@Param("now") Instant now, Pageable page);

    /**
     * ACTIVE → EXPIRED samo ako je kraj i dalje prošao: produženje (KO) koje stigne istovremeno
     * pomera endAt i menja verziju, pa ovaj UPDATE tada ništa ne menja.
     *
     * @return 1 ako je ovaj poziv proglasio istek, inače 0
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE ParkingSession s
               SET s.status = com.example.parking_backend.session.SessionStatus.EXPIRED,
                   s.version = s.version + 1
             WHERE s.id = :id
               AND s.status = com.example.parking_backend.session.SessionStatus.ACTIVE
               AND s.endAt <= :now
            """)
    int expire(@Param("id") Long id, @Param("now") Instant now);
}
