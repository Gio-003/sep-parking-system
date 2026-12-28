package com.example.parking_backend.payment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Ishod transakcije kako ga javlja PSP, iz webhook-a ili iz upita statusa. Obe putanje idu kroz
 * istu obradu ({@code PaymentOutcomeService}).
 */
public record PaymentOutcome(
        String merchantOrderId,
        UUID pspTransactionId,
        String status,
        BigDecimal amount,
        String currency,
        String paymentMethod,
        String globalTransactionId,
        Instant acquirerTimestamp) {

    /**
     * PSP je dao ishod (SUCCESS, FAILED, ERROR, EXPIRED, REFUNDED); INITIATED, REDIRECTED i
     * REFUND_PENDING nisu završni.
     */
    public boolean isFinal() {
        return "SUCCESS".equals(status) || "FAILED".equals(status) || "ERROR".equals(status)
                || "EXPIRED".equals(status) || "REFUNDED".equals(status);
    }

    public static PaymentOutcome from(PspWebhookEvent e) {
        return new PaymentOutcome(e.merchantOrderId(), e.pspTransactionId(), e.status(), e.amount(), e.currency(),
                e.paymentMethod(), e.globalTransactionId(), e.acquirerTimestamp());
    }

    public static PaymentOutcome from(PspTransaction t) {
        return new PaymentOutcome(t.merchantOrderId(), t.pspTransactionId(), t.status(), t.amount(), t.currency(),
                t.paymentMethod(), t.globalTransactionId(), t.acquirerTimestamp());
    }
}
