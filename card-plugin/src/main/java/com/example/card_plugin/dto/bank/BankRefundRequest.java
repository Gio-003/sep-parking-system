package com.example.card_plugin.dto.bank;

import java.time.Instant;
import java.util.UUID;

/** Telo za {@code POST /bank/api/refunds}. */
public record BankRefundRequest(
        UUID globalTransactionId,
        String merchantId,
        String stan,
        Instant pspTimestamp) {
}
