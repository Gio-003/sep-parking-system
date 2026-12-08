package com.example.qr_plugin.dto.core;

import com.example.qr_plugin.model.QrPayment;
import com.example.qr_plugin.model.QrPaymentStatus;

import java.time.Instant;
import java.util.UUID;

/** (b) Telo za {@code POST {core}/api/internal/transactions/{pspTransactionId}/status}. */
public record CoreStatusNotification(
        String method,
        QrPaymentStatus status,
        UUID paymentId,
        String stan,
        Instant pspTimestamp,
        UUID globalTransactionId,
        Instant acquirerTimestamp) {

    public static final String METHOD = "QR";

    public static CoreStatusNotification from(QrPayment p) {
        return new CoreStatusNotification(METHOD, p.getStatus(), p.getPaymentId(), p.getStan(),
                p.getPspTimestamp(), p.getGlobalTransactionId(), p.getAcquirerTimestamp());
    }
}
