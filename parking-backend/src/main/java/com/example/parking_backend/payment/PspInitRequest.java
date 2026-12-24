package com.example.parking_backend.payment;

import java.math.BigDecimal;
import java.time.Instant;

/** Telo POST /api/v1/transactions (docs/parking-psp-api.md, odeljak 1). */
public record PspInitRequest(String merchantOrderId, BigDecimal amount, String currency, Instant merchantTimestamp) {
}
