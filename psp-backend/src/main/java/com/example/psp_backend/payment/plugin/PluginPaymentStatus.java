package com.example.psp_backend.payment.plugin;

import java.time.Instant;
import java.util.UUID;

/**
 * Odgovor na {@code GET {pluginUrl}/api/payments/{id}}. {@code status} je status plugina
 * (INITIATED, PENDING, SUCCESS, FAILED, ERROR, EXPIRED, REFUND_PENDING, REFUNDED),
 * zato je tekst a ne TransactionStatus.
 */
public record PluginPaymentStatus(UUID pspTransactionId, String status, String paymentId,
                                  String globalTransactionId, Instant acquirerTimestamp) {
}
