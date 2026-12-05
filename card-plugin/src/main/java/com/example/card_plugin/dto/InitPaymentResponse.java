package com.example.card_plugin.dto;

import com.example.card_plugin.model.CardPayment;

import java.time.Instant;
import java.util.UUID;

/** Odgovor na init: kuda Core preusmerava kupca i šta čuva uz svoju transakciju. */
public record InitPaymentResponse(
        UUID pspTransactionId,
        String paymentUrl,
        UUID paymentId,
        String stan,
        Instant pspTimestamp,
        Instant expiresAt) {

    public static InitPaymentResponse from(CardPayment p) {
        return new InitPaymentResponse(p.getPspTransactionId(), p.getPaymentUrl(), p.getPaymentId(),
                p.getStan(), p.getPspTimestamp(), p.getExpiresAt());
    }
}
