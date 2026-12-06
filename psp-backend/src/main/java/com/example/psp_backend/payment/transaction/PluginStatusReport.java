package com.example.psp_backend.payment.transaction;

import java.time.Instant;

/**
 * Ishod plaćanja kako ga javlja plugin: (b) {@code POST /api/internal/transactions/{id}/status}
 * ili odgovor na upit Core-a {@code GET {pluginUrl}/api/payments/{id}}.
 */
public record PluginStatusReport(TransactionStatus status, String paymentId, String stan, Instant pspTimestamp,
                                 String globalTransactionId, Instant acquirerTimestamp) {
}
