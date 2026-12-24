package com.example.acquirer_bank.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Podaci koje forma prikazuje (samo kao tekst; iznos se ne šalje nazad pri plaćanju). */
public record PaymentFormResponse(
        UUID paymentId, BigDecimal amount, String currency, String merchantName, Instant expiresAt) {
}
