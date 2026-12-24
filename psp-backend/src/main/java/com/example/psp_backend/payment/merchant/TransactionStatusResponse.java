package com.example.psp_backend.payment.merchant;

import com.example.psp_backend.payment.transaction.PspTransaction;
import com.example.psp_backend.payment.transaction.TransactionStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

/**
 * Odgovor GET /api/v1/transactions (docs/parking-psp-api.md, odeljak 4). {@code paymentMethod},
 * {@code globalTransactionId} i {@code acquirerTimestamp} su null dok ih plugin ne upiše.
 */
public record TransactionStatusResponse(UUID pspTransactionId, String merchantOrderId, TransactionStatus status,
                                        BigDecimal amount, String currency, String paymentMethod,
                                        String globalTransactionId, Instant acquirerTimestamp,
                                        Instant createdAt, Instant updatedAt) {

    static TransactionStatusResponse of(PspTransaction t) {
        return new TransactionStatusResponse(t.getPspTransactionId(), t.getMerchantOrderId(), t.getStatus(),
                t.getAmount().setScale(2, RoundingMode.UNNECESSARY), t.getCurrency(), t.getPaymentMethod(),
                t.getGlobalTransactionId(), t.getAcquirerTimestamp(), t.getCreatedAt(), t.getUpdatedAt());
    }
}
