package com.example.card_plugin.dto.bank;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Odgovor banke na refundaciju. */
public record BankRefundResponse(
        UUID paymentId,
        String merchantId,
        String stan,
        Instant pspTimestamp,
        UUID globalTransactionId,
        BigDecimal amount,
        String currency,
        BankPaymentStatus status) {
}
