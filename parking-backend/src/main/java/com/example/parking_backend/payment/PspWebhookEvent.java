package com.example.parking_backend.payment;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Telo webhook-a PSP-a (docs/parking-psp-api.md, odeljak 3). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PspWebhookEvent(
        String eventId,
        String eventType,
        UUID pspTransactionId,
        String merchantOrderId,
        String status,
        BigDecimal amount,
        String currency,
        String paymentMethod,
        String globalTransactionId,
        Instant acquirerTimestamp,
        Instant occurredAt) {
}
