package com.example.acquirer_bank.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Odgovor na upit PSP-a za status (po MERCHANT_ID + STAN + PSP_TIMESTAMP). */
public record TransactionStatusResponse(
        UUID paymentId,
        String merchantId,
        String stan,
        Instant pspTimestamp,
        BigDecimal amount,
        String currency,
        PaymentStatus status,
        UUID globalTransactionId,
        Instant acquirerTimestamp) {
}
