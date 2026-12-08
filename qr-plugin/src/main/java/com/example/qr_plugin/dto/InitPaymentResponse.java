package com.example.qr_plugin.dto;

import com.example.qr_plugin.model.QrPayment;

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

    public static InitPaymentResponse from(QrPayment p) {
        return new InitPaymentResponse(p.getPspTransactionId(), p.getPaymentUrl(), p.getPaymentId(),
                p.getStan(), p.getPspTimestamp(), p.getExpiresAt());
    }
}
