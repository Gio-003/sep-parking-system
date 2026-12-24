package com.example.acquirer_bank.dto;

import java.time.Instant;
import java.util.UUID;

/** PAYMENT_ID i PAYMENT_URL na koji PSP preusmerava kupca. */
public record CreatePaymentResponse(UUID paymentId, String paymentUrl, Instant expiresAt) {
}
