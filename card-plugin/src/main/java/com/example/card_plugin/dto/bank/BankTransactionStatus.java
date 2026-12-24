package com.example.card_plugin.dto.bank;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Odgovor banke na {@code GET /bank/api/transactions?merchantId&stan&pspTimestamp}. */
public record BankTransactionStatus(
        UUID paymentId,
        String merchantId,
        String stan,
        Instant pspTimestamp,
        BigDecimal amount,
        String currency,
        BankPaymentStatus status,
        UUID globalTransactionId,
        Instant acquirerTimestamp) {
}
