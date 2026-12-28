package com.example.parking_backend.session;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

/** Produženje posle pokretanja plaćanja: frontend preusmerava na {@code paymentPageUrl}. */
public record ExtensionView(
        String merchantOrderId,
        ExtensionStatus status,
        int durationMinutes,
        BigDecimal amount,
        String currency,
        String paymentPageUrl,
        UUID pspTransactionId,
        Long sessionId,
        Instant baseEndAt,
        Instant newEndAt,
        Instant createdAt) {

    static ExtensionView of(SessionExtension extension, String paymentPageUrl) {
        return new ExtensionView(extension.getMerchantOrderId(), extension.getStatus(), extension.getMinutes(),
                extension.getAmount().setScale(2, RoundingMode.HALF_UP), extension.getCurrency(), paymentPageUrl,
                extension.getPspTransactionId(), extension.getSession().getId(), extension.getBaseEndAt(),
                extension.getNewEndAt(), extension.getCreatedAt());
    }
}
