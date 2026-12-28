package com.example.acquirer_bank.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Ishod refundacije; ponovljen zahtev vraća isto telo. */
public record RefundResponse(
        UUID paymentId,
        String merchantId,
        String stan,
        Instant pspTimestamp,
        UUID globalTransactionId,
        BigDecimal amount,
        String currency,
        PaymentStatus status) {
}
