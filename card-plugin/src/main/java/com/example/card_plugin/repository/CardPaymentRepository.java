package com.example.card_plugin.repository;

import com.example.card_plugin.model.CardPayment;
import com.example.card_plugin.model.CardPaymentStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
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
                   p.updatedAt = :now,
                   p.version = p.version + 1
             WHERE p.id = :id
               AND p.status = com.example.card_plugin.model.CardPaymentStatus.INITIATED
            """)
    int markInitRejected(@Param("id") Long id, @Param("now") Instant now);

    /** Samo za proveru u testovima i logovima: trenutni status bez učitavanja celog reda. */
    @Query("SELECT p.status FROM CardPayment p WHERE p.pspTransactionId = :pspTransactionId")
    Optional<CardPaymentStatus> findStatus(@Param("pspTransactionId") UUID pspTransactionId);
}
