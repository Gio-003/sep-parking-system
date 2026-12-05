package com.example.card_plugin.dto;

import com.example.card_plugin.model.CardPayment;
import com.example.card_plugin.model.CardPaymentStatus;

import java.time.Instant;
import java.util.UUID;

/** Odgovor na {@code GET /card/api/payments/{pspTransactionId}}. */
public record PaymentStatusResponse(
        UUID pspTransactionId,
        CardPaymentStatus status,
        UUID paymentId,
        UUID globalTransactionId,
        Instant acquirerTimestamp) {

    public static PaymentStatusResponse from(CardPayment p) {
        return new PaymentStatusResponse(p.getPspTransactionId(), p.getStatus(), p.getPaymentId(),
                p.getGlobalTransactionId(), p.getAcquirerTimestamp());
    }
}
