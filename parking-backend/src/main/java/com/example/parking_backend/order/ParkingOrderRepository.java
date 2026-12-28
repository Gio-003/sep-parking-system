package com.example.parking_backend.order;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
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

public interface ParkingOrderRepository extends JpaRepository<ParkingOrder, Long> {

    Optional<ParkingOrder> findByMerchantOrderId(String merchantOrderId);

    @EntityGraph(attributePaths = {"zone", "vehicle", "session", "parentSession"})
    Optional<ParkingOrder> findWithDetailsByMerchantOrderIdAndUserId(String merchantOrderId, Long userId);

    /**
     * Zaključava porudžbinu do kraja DB transakcije: webhook, upit statusa i reconciler mogu da
     * stignu istovremeno, a ishod primenjuje samo prvi (ostali vide završni status).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM ParkingOrder o WHERE o.merchantOrderId = :merchantOrderId")
    Optional<ParkingOrder> findForUpdate(@Param("merchantOrderId") String merchantOrderId);

    /** Uplate kojima je sesija pokrenuta ili produžena (KO), prva prva. */
    List<ParkingOrder> findBySessionIdOrderByCreatedAtAsc(Long sessionId);

    @EntityGraph(attributePaths = {"zone", "vehicle", "session", "parentSession"})
    List<ParkingOrder> findByUserIdOrderByCreatedAtDesc(Long userId, Pageable page);

    /**
     * Nedovršena porudžbina istog korisnika za isto vozilo, zonu i trajanje (zaštita od duplog
     * klika i ponovnog slanja forme): umesto nove vraća se ista, sa istim linkom za plaćanje.
     */
    @Query("""
            SELECT o FROM ParkingOrder o
             WHERE o.user.id = :userId
               AND o.vehicle.id = :vehicleId
               AND o.zone.id = :zoneId
               AND o.durationMinutes = :durationMinutes
               AND o.type = com.example.parking_backend.order.OrderType.NEW
               AND o.status IN (com.example.parking_backend.order.OrderStatus.CREATED,
                                com.example.parking_backend.order.OrderStatus.PENDING)
               AND o.createdAt > :since
             ORDER BY o.id DESC
            """)
    List<ParkingOrder> findOpen(@Param("userId") Long userId, @Param("vehicleId") Long vehicleId,
                                @Param("zoneId") Long zoneId, @Param("durationMinutes") int durationMinutes,
                                @Param("since") Instant since, Pageable page);

    /**
     * Porudžbine bez ishoda napravljene između {@code createdAfter} i {@code createdBefore}, koje
     * nisu proveravane posle {@code checkedBefore}. Najstarije prve.
     * {@code REFUND_PENDING} se proverava bez starosne granice: refundacija mora da se završi.
     */
    @Query("""
            SELECT o.merchantOrderId FROM ParkingOrder o
             WHERE (
                     (o.status IN (com.example.parking_backend.order.OrderStatus.CREATED,
                                   com.example.parking_backend.order.OrderStatus.PENDING)
                      AND o.createdAt < :createdBefore
                      AND o.createdAt > :createdAfter)
                     OR o.status = com.example.parking_backend.order.OrderStatus.REFUND_PENDING
                   )
               AND (o.statusCheckedAt IS NULL OR o.statusCheckedAt < :checkedBefore)
             ORDER BY o.id
            """)
    List<String> findNeedingStatusCheck(@Param("createdAfter") Instant createdAfter,
                                        @Param("createdBefore") Instant createdBefore,
                                        @Param("checkedBefore") Instant checkedBefore, Pageable page);

    /** Porudžbine koje čekaju refundaciju kod PSP-a. */
    @Query("""
            SELECT o.merchantOrderId FROM ParkingOrder o
             WHERE o.status = com.example.parking_backend.order.OrderStatus.REFUND_PENDING
             ORDER BY o.id
            """)
    List<String> findRefundPending(Pageable page);

    /**
     * Beleži upit statusa. Atomski je: od istovremenih provera iste porudžbine (stranica rezultata,
     * reconciler) PSP pita samo onaj poziv koji dobije 1.
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE ParkingOrder o SET o.statusCheckedAt = :now
             WHERE o.id = :id
               AND o.status IN (com.example.parking_backend.order.OrderStatus.CREATED,
                                com.example.parking_backend.order.OrderStatus.PENDING,
                                com.example.parking_backend.order.OrderStatus.REFUND_PENDING)
               AND (o.statusCheckedAt IS NULL OR o.statusCheckedAt < :checkedBefore)
            """)
    int claimStatusCheck(@Param("id") Long id, @Param("now") Instant now,
                         @Param("checkedBefore") Instant checkedBefore);
}
