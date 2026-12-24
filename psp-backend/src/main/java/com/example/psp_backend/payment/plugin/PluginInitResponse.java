package com.example.psp_backend.payment.plugin;

import java.time.Instant;
import java.util.UUID;

/** Odgovor plugina na init (201 nova forma, 200 ponovljen init). */
public record PluginInitResponse(UUID pspTransactionId, String paymentUrl, String paymentId, String stan,
                                 Instant pspTimestamp, Instant expiresAt) {
}
