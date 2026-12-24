package com.example.card_plugin.dto.core;

import com.example.card_plugin.model.CardPayment;
import com.example.card_plugin.model.CardPaymentStatus;

import java.time.Instant;
import java.util.UUID;

/** (b) Telo za {@code POST {core}/api/internal/transactions/{pspTransactionId}/status}. */
public record CoreStatusNotification(
        String method,
        CardPaymentStatus status,
        UUID paymentId,
        String stan,
        Instant pspTimestamp,
        UUID globalTransactionId,
        Instant acquirerTimestamp) {

    public static final String METHOD = "CARD";

    public static CoreStatusNotification from(CardPayment p) {
        return new CoreStatusNotification(METHOD, p.getStatus(), p.getPaymentId(), p.getStan(),
                p.getPspTimestamp(), p.getGlobalTransactionId(), p.getAcquirerTimestamp());
    }
}
