package com.example.acquirer_bank.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Skenirani QR kod u mobilnoj aplikaciji: šta će klijent platiti, pre potvrde. */
public record QrPreviewResponse(
        UUID paymentId,
        String recipientName,
        String recipientAccount,
        BigDecimal amountRsd,
        BigDecimal originalAmount,
        String originalCurrency,
        String paymentCode,
        String purpose,
        String reference,
        Instant expiresAt,
        String payerAccount,
        BigDecimal availableBalance) {
}
