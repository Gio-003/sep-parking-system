package com.example.paypal_plugin.dto.core;

import com.example.paypal_plugin.model.PayPalPayment;
import com.example.paypal_plugin.model.PayPalPaymentStatus;

import java.time.Instant;

public record CoreStatusNotification(String method, PayPalPaymentStatus status, String paymentId, String stan,
                                     Instant pspTimestamp, String globalTransactionId, Instant acquirerTimestamp) {

    public static final String METHOD = "PAYPAL";

    public static CoreStatusNotification from(PayPalPayment p) {
        return new CoreStatusNotification(METHOD, p.getStatus(), p.getOrderId(), null, p.getCreatedAt(),
                p.getCaptureId(), p.getCapturedAt());
    }
}
