package com.example.acquirer_bank.dto;

import java.math.BigDecimal;
import java.util.UUID;

/** Ishod plaćanja QR kodom u mobilnoj aplikaciji. */
public record QrPayResponse(UUID paymentId, PaymentStatus status, String message, BigDecimal amountRsd,
                            UUID globalTransactionId) {
}
