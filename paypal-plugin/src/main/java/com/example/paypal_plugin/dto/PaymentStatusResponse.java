package com.example.paypal_plugin.dto;

import com.example.paypal_plugin.model.PayPalPayment;
import com.example.paypal_plugin.model.PayPalPaymentStatus;

import java.time.Instant;
import java.util.UUID;

public record PaymentStatusResponse(UUID pspTransactionId, PayPalPaymentStatus status, String paymentId,
                                    String globalTransactionId, Instant acquirerTimestamp) {

    public static PaymentStatusResponse from(PayPalPayment p) {
        return new PaymentStatusResponse(p.getPspTransactionId(), p.getStatus(), p.getOrderId(),
                p.getCaptureId(), p.getCapturedAt());
    }
}
