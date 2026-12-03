package com.example.card_plugin.repository;

import com.example.card_plugin.model.CardPayment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface CardPaymentRepository extends JpaRepository<CardPayment, Long> {

    Optional<CardPayment> findByPspTransactionId(UUID pspTransactionId);

    Optional<CardPayment> findByPaymentId(UUID paymentId);

    /** Uparivanje callback-a banke: ista trojka koju banka koristi kao jedinstven ključ. */
    Optional<CardPayment> findByAcquirerMerchantIdAndStanAndPspTimestamp(
            String acquirerMerchantId, String stan, Instant pspTimestamp);
}
