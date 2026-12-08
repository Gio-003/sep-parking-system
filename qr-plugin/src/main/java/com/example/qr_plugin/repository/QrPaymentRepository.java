package com.example.qr_plugin.repository;

import com.example.qr_plugin.model.QrPayment;
import com.example.qr_plugin.model.QrPaymentStatus;
import com.example.qr_plugin.model.CoreNotifyResult;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface QrPaymentRepository extends JpaRepository<QrPayment, Long> {

    Optional<QrPayment> findByPspTransactionId(UUID pspTransactionId);

    Optional<QrPayment> findByPaymentId(UUID paymentId);


    /**
     * Upisuje formu koju je banka izdala (INITIATED → PENDING). Atomski je: od dva istovremena
     * init-a sa istim pspTransactionId upisuje samo prvi, a drugi pročita njegov red (banka je
     * obojici vratila istu formu, jer su poslali isti STAN i pspTimestamp).
     *
     * @return 1 ako je ovaj poziv upisao formu, 0 ako je već upisana ili red nije INITIATED
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE QrPayment p
               SET p.paymentId = :paymentId,
                   p.paymentUrl = :paymentUrl,
                   p.expiresAt = :expiresAt,
                   p.status = com.example.qr_plugin.model.QrPaymentStatus.PENDING,
                   p.updatedAt = :now,
                   p.version = p.version + 1
             WHERE p.id = :id
               AND p.status = com.example.qr_plugin.model.QrPaymentStatus.INITIATED
               AND p.paymentId IS NULL
            """)
    int markPending(@Param("id") Long id, @Param("paymentId") UUID paymentId,
                    @Param("paymentUrl") String paymentUrl, @Param("expiresAt") Instant expiresAt,
                    @Param("now") Instant now);

    /**
     * Banka je definitivno odbila init (4xx): red ide u ERROR. Core je za to saznao iz
     * sinhronog odgovora na init, pa se {@code coreNotifiedAt} odmah postavlja i reconciler
     * mu ovaj status ne šalje ponovo.
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE QrPayment p
               SET p.status = com.example.qr_plugin.model.QrPaymentStatus.ERROR,
                   p.coreNotifiedAt = :now,
                   p.coreNotifyResult = com.example.qr_plugin.model.CoreNotifyResult.INIT_RESPONSE,
                   p.updatedAt = :now,
                   p.version = p.version + 1
             WHERE p.id = :id
               AND p.status = com.example.qr_plugin.model.QrPaymentStatus.INITIATED
            """)
    int markInitRejected(@Param("id") Long id, @Param("now") Instant now);

    /**
     * Upisuje završni status koji je potvrdila banka. Atomski je: povratak kupca, upit Core-a i
     * reconciler mogu da stignu istovremeno, a status upisuje (i Core-u šalje) samo onaj
     * poziv koji dobije 1. Završni status se nikad ne prepisuje.
     * {@code paymentId} se popunjava samo ako ga red još nema (init čiji odgovor nije stigao).
     *
     * @return 1 ako je ovaj poziv upisao status, inače 0
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE QrPayment p
               SET p.status = :status,
                   p.paymentId = COALESCE(p.paymentId, :paymentId),
                   p.globalTransactionId = :globalTransactionId,
                   p.acquirerTimestamp = :acquirerTimestamp,
                   p.updatedAt = :now,
                   p.version = p.version + 1
             WHERE p.id = :id
               AND p.status IN (com.example.qr_plugin.model.QrPaymentStatus.INITIATED,
                                com.example.qr_plugin.model.QrPaymentStatus.PENDING)
            """)
    int applyFinalStatus(@Param("id") Long id, @Param("status") QrPaymentStatus status,
                         @Param("paymentId") UUID paymentId,
                         @Param("globalTransactionId") UUID globalTransactionId,
                         @Param("acquirerTimestamp") Instant acquirerTimestamp,
                         @Param("now") Instant now);

    /** Broji pokušaje slanja statusa Core-u (za log i nadzor). */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE QrPayment p SET p.coreNotifyAttempts = p.coreNotifyAttempts + 1 WHERE p.id = :id")
    int incrementCoreNotifyAttempts(@Param("id") Long id);

    /**
     * Core je definitivno odgovorio; posle ovoga se status više ne šalje.
     *
     * @return 1 ako je ovaj poziv zabeležio odgovor, 0 ako je već zabeležen
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE QrPayment p
               SET p.coreNotifiedAt = :now,
                   p.coreNotifyResult = :result,
                   p.version = p.version + 1
             WHERE p.id = :id
               AND p.coreNotifiedAt IS NULL
            """)
    int markCoreNotified(@Param("id") Long id, @Param("result") CoreNotifyResult result,
                         @Param("now") Instant now);

    /** Samo za proveru u testovima i logovima: trenutni status bez učitavanja celog reda. */
    @Query("SELECT p.status FROM QrPayment p WHERE p.pspTransactionId = :pspTransactionId")
    Optional<QrPaymentStatus> findStatus(@Param("pspTransactionId") UUID pspTransactionId);

    /**
     * Reconciler: sva QR plaćanja koja čekaju uplatu (banka ne šalje callback, pa se pita dok QR
     * važi i posle toga, dok ne vrati ishod), i init-i bez odgovora banke napravljeni pre
     * {@code initiatedBefore}. Najstariji prvi.
     */
    @Query("""
            SELECT p FROM QrPayment p
             WHERE p.status = com.example.qr_plugin.model.QrPaymentStatus.PENDING
                OR (p.status = com.example.qr_plugin.model.QrPaymentStatus.INITIATED
                    AND p.createdAt < :initiatedBefore)
             ORDER BY p.id
            """)
    List<QrPayment> findUnresolved(@Param("initiatedBefore") Instant initiatedBefore, Pageable page);

    /** Reconciler: završni statusi koje Core nije potvrdio, a nisu menjani posle {@code before}. */
    @Query("""
            SELECT p FROM QrPayment p
             WHERE p.status NOT IN (com.example.qr_plugin.model.QrPaymentStatus.INITIATED,
                                    com.example.qr_plugin.model.QrPaymentStatus.PENDING)
               AND p.coreNotifiedAt IS NULL
               AND p.updatedAt < :before
             ORDER BY p.id
            """)
    List<QrPayment> findUndelivered(@Param("before") Instant before, Pageable page);
}
