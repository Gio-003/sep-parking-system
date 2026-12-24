package com.example.psp_backend.payment.internal;

import com.example.psp_backend.payment.transaction.TransactionStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/** (b) Telo {@code POST /api/internal/transactions/{id}/status} (docs/card-plugin-api.md). */
public record PluginStatusRequest(
        @NotBlank(message = "Obavezno polje") @Size(max = 20) String method,
        @NotNull(message = "Obavezno polje") TransactionStatus status,
        @Size(max = 64) String paymentId,
        @Size(max = 32) String stan,
        Instant pspTimestamp,
        @Size(max = 64) String globalTransactionId,
        Instant acquirerTimestamp) {
}
