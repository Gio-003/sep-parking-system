package com.example.card_plugin.dto.bank;

import java.math.BigDecimal;
import java.time.Instant;

/** {@code POST /bank/api/payment-requests} (MERCHANT_ID, AMOUNT, CURRENCY, STAN, PSP_TIMESTAMP). */
public record BankCreatePaymentRequest(
        String merchantId,
        BigDecimal amount,
        String currency,
        String stan,
        Instant pspTimestamp) {
}
