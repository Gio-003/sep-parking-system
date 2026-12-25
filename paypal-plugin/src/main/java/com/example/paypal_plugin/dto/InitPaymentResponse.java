package com.example.paypal_plugin.dto;

import com.example.paypal_plugin.model.PayPalPayment;

import java.time.Instant;
import java.util.UUID;

public record InitPaymentResponse(UUID pspTransactionId, String paymentUrl, String paymentId, String stan,
                                  Instant pspTimestamp, Instant expiresAt) {

    public static InitPaymentResponse from(PayPalPayment p) {
        return new InitPaymentResponse(p.getPspTransactionId(), p.getPaymentUrl(), p.getOrderId(), null,
                p.getCreatedAt(), p.getExpiresAt());
    }
}
