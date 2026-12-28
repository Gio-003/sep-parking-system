package com.example.acquirer_bank.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/**
 * Refundacija uspešnog plaćanja. Identifikacija je {@code globalTransactionId}, ili
 * {@code merchantId + stan + pspTimestamp}, ili oba (moraju pokazivati na isti red).
 */
public record RefundRequest(
        UUID globalTransactionId,
        @Size(max = 64) String merchantId,
        @Pattern(regexp = "^\\d{1,32}$", message = "STAN mora imati 1-32 cifre") String stan,
        Instant pspTimestamp) {

    public boolean hasGlobalId() {
        return globalTransactionId != null;
    }

    public boolean hasMerchantKey() {
        return merchantId != null && !merchantId.isBlank() && stan != null && pspTimestamp != null;
    }
}
