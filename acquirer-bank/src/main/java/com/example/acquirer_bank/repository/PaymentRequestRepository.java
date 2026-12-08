package com.example.acquirer_bank.repository;

import com.example.acquirer_bank.model.PaymentRequest;
import com.example.acquirer_bank.model.PaymentRequestStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface PaymentRequestRepository extends JpaRepository<PaymentRequest, Long> {

    Optional<PaymentRequest> findByPaymentId(UUID paymentId);

    Optional<PaymentRequest> findByQrReference(String qrReference);

    Optional<PaymentRequest> findByMerchantIdAndStanAndPspTimestamp(
            String merchantId, String stan, Instant pspTimestamp);

    /**
     * Troši jedini dozvoljeni pokušaj plaćanja jednim atomskim UPDATE-om. Od dva istovremena
     * POST-a (dupli klik, dva taba) baza propušta tačno jedan: drugi čeka na zaključan red i
     * posle commit-a prvog više ne zadovoljava {@code attemptUsed = false}.
     * <p>
     * Ima sopstvenu transakciju koja se odmah commituje, tako da pokušaj ostaje potrošen
     * i ako kasnija obrada kartice pukne.
     *
     * @return true ako je ovaj poziv dobio pokušaj; false ako je već iskorišćen, forma
     *         istekla ili PAYMENT_ID ne postoji
     */
    @Transactional
    default boolean claimAttempt(UUID paymentId, Instant now) {
        return tryClaimAttempt(paymentId, now, PaymentRequestStatus.CREATED, PaymentRequestStatus.USED) == 1;
    }

    /** Ne zvati direktno; koristiti {@link #claimAttempt(UUID, Instant)}. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE PaymentRequest p
               SET p.attemptUsed = true,
                   p.status = :used,
                   p.usedAt = :now
             WHERE p.paymentId = :paymentId
               AND p.attemptUsed = false
               AND p.status = :created
               AND p.expiresAt > :now
            """)
    int tryClaimAttempt(@Param("paymentId") UUID paymentId, @Param("now") Instant now,
                        @Param("created") PaymentRequestStatus created,
                        @Param("used") PaymentRequestStatus used);

    /**
     * Označava neiskorišćenu formu kojoj je prošao rok kao EXPIRED. Atomski je, pa samo
     * jedan pozivalac dobije true i samo on šalje PSP-u obaveštenje o isteku.
     */
    @Transactional
    default boolean markExpired(UUID paymentId, Instant now) {
        return tryMarkExpired(paymentId, now, PaymentRequestStatus.CREATED, PaymentRequestStatus.EXPIRED) == 1;
    }

    /** Ne zvati direktno; koristiti {@link #markExpired(UUID, Instant)}. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE PaymentRequest p
               SET p.status = :expired
             WHERE p.paymentId = :paymentId
               AND p.attemptUsed = false
               AND p.status = :created
               AND p.expiresAt <= :now
            """)
    int tryMarkExpired(@Param("paymentId") UUID paymentId, @Param("now") Instant now,
                       @Param("created") PaymentRequestStatus created,
                       @Param("expired") PaymentRequestStatus expired);
}
