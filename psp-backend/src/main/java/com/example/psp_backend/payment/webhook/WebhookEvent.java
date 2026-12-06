package com.example.psp_backend.payment.webhook;

import com.example.psp_backend.payment.transaction.TransactionStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Telo webhook-a (docs/parking-psp-api.md, odeljak 3). */
public record WebhookEvent(UUID eventId, String eventType, UUID pspTransactionId, String merchantOrderId,
                           TransactionStatus status, BigDecimal amount, String currency, String paymentMethod,
                           String globalTransactionId, Instant acquirerTimestamp, Instant occurredAt) {

    public static final String TYPE = "transaction.status";
}
