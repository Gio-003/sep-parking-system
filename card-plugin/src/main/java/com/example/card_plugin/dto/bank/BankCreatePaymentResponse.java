package com.example.card_plugin.dto.bank;

import java.time.Instant;
import java.util.UUID;

/** Odgovor banke: PAYMENT_ID, PAYMENT_URL i rok forme. */
public record BankCreatePaymentResponse(UUID paymentId, String paymentUrl, Instant expiresAt) {
}
