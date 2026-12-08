package com.example.qr_plugin.dto;

import com.example.qr_plugin.model.QrPayment;
import com.example.qr_plugin.model.QrPaymentStatus;

import java.time.Instant;
import java.util.UUID;

/** Odgovor na {@code GET /qr/api/payments/{pspTransactionId}}. */
public record PaymentStatusResponse(
        UUID pspTransactionId,
        QrPaymentStatus status,
        UUID paymentId,
        UUID globalTransactionId,
        Instant acquirerTimestamp) {

    public static PaymentStatusResponse from(QrPayment p) {
        return new PaymentStatusResponse(p.getPspTransactionId(), p.getStatus(), p.getPaymentId(),
                p.getGlobalTransactionId(), p.getAcquirerTimestamp());
    }
}
