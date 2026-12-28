package com.example.card_plugin.repository;

import com.example.card_plugin.model.CardPayment;
import com.example.card_plugin.model.CardPaymentStatus;
import com.example.card_plugin.model.CoreNotifyResult;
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

public interface CardPaymentRepository extends JpaRepository<CardPayment, Long> {

    Optional<CardPayment> findByPspTransactionId(UUID pspTransactionId);

    Optional<CardPayment> findByPaymentId(UUID paymentId);

    /** Uparivanje callback-a banke: ista trojka koju banka koristi kao jedinstven ključ. */
    Optional<CardPayment> findByAcquirerMerchantIdAndStanAndPspTimestamp(
            String acquirerMerchantId, String stan, Instant pspTimestamp);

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
            UPDATE CardPayment p
               SET p.paymentId = :paymentId,
                   p.paymentUrl = :paymentUrl,
                   p.expiresAt = :expiresAt,
                   p.status = com.example.card_plugin.model.CardPaymentStatus.PENDING,
                   p.updatedAt = :now,
                   p.version = p.version + 1
             WHERE p.id = :id
               AND p.status = com.example.card_plugin.model.CardPaymentStatus.INITIATED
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
            UPDATE CardPayment p
               SET p.status = com.example.card_plugin.model.CardPaymentStatus.ERROR,
                   p.coreNotifiedAt = :now,
                   p.coreNotifyResult = com.example.card_plugin.model.CoreNotifyResult.INIT_RESPONSE,
                   p.updatedAt = :now,
                   p.version = p.version + 1
             WHERE p.id = :id
               AND p.status = com.example.card_plugin.model.CardPaymentStatus.INITIATED
            """)
    int markInitRejected(@Param("id") Long id, @Param("now") Instant now);

    /**
     * Upisuje završni status koji je potvrdila banka. Atomski je: callback, povratak kupca i
     * reconciler mogu da stignu istovremeno, a status upisuje (i Core-u šalje) samo onaj
     * poziv koji dobije 1. Završni status se nikad ne prepisuje.
     * {@code paymentId} se popunjava samo ako ga red još nema (init čiji odgovor nije stigao).
     *
     * @return 1 ako je ovaj poziv upisao status, inače 0
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE CardPayment p
               SET p.status = :status,
                   p.paymentId = COALESCE(p.paymentId, :paymentId),
                   p.globalTransactionId = :globalTransactionId,
                   p.acquirerTimestamp = :acquirerTimestamp,
                   p.updatedAt = :now,
                   p.version = p.version + 1
             WHERE p.id = :id
               AND p.status IN (com.example.card_plugin.model.CardPaymentStatus.INITIATED,
                                com.example.card_plugin.model.CardPaymentStatus.PENDING)
            """)
    int applyFinalStatus(@Param("id") Long id, @Param("status") CardPaymentStatus status,
                         @Param("paymentId") UUID paymentId,
                         @Param("globalTransactionId") UUID globalTransactionId,
                         @Param("acquirerTimestamp") Instant acquirerTimestamp,
                         @Param("now") Instant now);

    /** Broji pokušaje slanja statusa Core-u (za log i nadzor). */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE CardPayment p SET p.coreNotifyAttempts = p.coreNotifyAttempts + 1 WHERE p.id = :id")
    int incrementCoreNotifyAttempts(@Param("id") Long id);

    /**
     * Core je definitivno odgovorio; posle ovoga se status više ne šalje.
     *
     * @return 1 ako je ovaj poziv zabeležio odgovor, 0 ako je već zabeležen
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE CardPayment p
               SET p.coreNotifiedAt = :now,
                   p.coreNotifyResult = :result,
                   p.version = p.version + 1
             WHERE p.id = :id
               AND p.coreNotifiedAt IS NULL
            """)
    int markCoreNotified(@Param("id") Long id, @Param("result") CoreNotifyResult result,
                         @Param("now") Instant now);

    /** Samo za proveru u testovima i logovima: trenutni status bez učitavanja celog reda. */
    @Query("SELECT p.status FROM CardPayment p WHERE p.pspTransactionId = :pspTransactionId")
    Optional<CardPaymentStatus> findStatus(@Param("pspTransactionId") UUID pspTransactionId);

    /**
     * Reconciler: plaćanja bez ishoda kojima je forma istekla pre {@code pendingBefore}, i init-i
     * bez odgovora banke napravljeni pre {@code initiatedBefore}. Najstariji prvi.
     */
    @Query("""
            SELECT p FROM CardPayment p
             WHERE (p.status = com.example.card_plugin.model.CardPaymentStatus.PENDING
                    AND p.expiresAt < :pendingBefore)
                OR (p.status = com.example.card_plugin.model.CardPaymentStatus.INITIATED
                    AND p.createdAt < :initiatedBefore)
             ORDER BY p.id
            """)
    List<CardPayment> findStale(@Param("pendingBefore") Instant pendingBefore,
                                @Param("initiatedBefore") Instant initiatedBefore, Pageable page);

    /** Reconciler: završni statusi koje Core nije potvrdio, a nisu menjani posle {@code before}. */
    @Query("""
            SELECT p FROM CardPayment p
             WHERE p.status NOT IN (com.example.card_plugin.model.CardPaymentStatus.INITIATED,
                                    com.example.card_plugin.model.CardPaymentStatus.PENDING,
                                    com.example.card_plugin.model.CardPaymentStatus.REFUND_PENDING)
               AND p.coreNotifiedAt IS NULL
               AND p.updatedAt < :before
             ORDER BY p.id
            """)
    List<CardPayment> findUndelivered(@Param("before") Instant before, Pageable page);

    /** Reconciler: refundacije koje banka još nije potvrdila. */
    @Query("""
            SELECT p FROM CardPayment p
             WHERE p.status = com.example.card_plugin.model.CardPaymentStatus.REFUND_PENDING
             ORDER BY p.id
            """)
    List<CardPayment> findRefundPending(Pageable page);

    /**
     * SUCCESS → REFUND_PENDING kad banka nije dostupna. Ponovljen poziv na već REFUND_PENDING
     * vraća 0 i red ostaje za reconciler.
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE CardPayment p
               SET p.status = com.example.card_plugin.model.CardPaymentStatus.REFUND_PENDING,
                   p.updatedAt = :now,
                   p.version = p.version + 1
             WHERE p.id = :id
               AND p.status = com.example.card_plugin.model.CardPaymentStatus.SUCCESS
            """)
    int markRefundPending(@Param("id") Long id, @Param("now") Instant now);

    /**
     * SUCCESS ili REFUND_PENDING → REFUNDED. {@code coreNotifiedAt} se briše da Core dobije
     * REFUNDED i ako je SUCCESS već bio isporučen. Završni REFUNDED se ne prepisuje.
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE CardPayment p
               SET p.status = com.example.card_plugin.model.CardPaymentStatus.REFUNDED,
                   p.coreNotifiedAt = NULL,
                   p.coreNotifyResult = NULL,
                   p.updatedAt = :now,
                   p.version = p.version + 1
             WHERE p.id = :id
               AND p.status IN (com.example.card_plugin.model.CardPaymentStatus.SUCCESS,
                                com.example.card_plugin.model.CardPaymentStatus.REFUND_PENDING)
            """)
    int markRefunded(@Param("id") Long id, @Param("now") Instant now);
}
