package com.example.parking_backend.session;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Trajanja kojima se sesija sada može produžiti, sa cenama od starog {@code endAt}.
 *
 * @param maxDurationMinutes najduže trajanje koje staje u maksimum sesije i kraj naplate
 * @param unavailableReason  zašto se sesija sada ne može produžiti ({@code options} je tada prazno)
 */
public record ExtensionQuoteView(
        Long sessionId,
        Instant baseEndAt,
        String currency,
        Instant calculatedAt,
        int maxDurationMinutes,
        List<Option> options,
        String unavailableReason) {

    public record Option(int durationMinutes, BigDecimal amount, Instant newEndAt) {
    }
}
