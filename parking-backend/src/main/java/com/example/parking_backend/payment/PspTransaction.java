package com.example.parking_backend.payment;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Transakcija kako je vidi PSP: odgovor na init (1) i na upit statusa (4). Polja koja jedan od
 * odgovora nema su null.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PspTransaction(
        UUID pspTransactionId,
        String merchantOrderId,
        String status,
        BigDecimal amount,
        String currency,
        String paymentPageUrl,
        Instant expiresAt,
        String paymentMethod,
        String globalTransactionId,
        Instant acquirerTimestamp) {
}
