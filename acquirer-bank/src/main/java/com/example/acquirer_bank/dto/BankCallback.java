package com.example.acquirer_bank.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * Obaveštenje banke PSP-u o ishodu (STAN, PAYMENT_ID, status, GLOBAL_TRANSACTION_ID,
 * ACQUIRER_TIMESTAMP). merchantId i pspTimestamp su dodati da card-plugin lakše upari zahtev.
 * globalTransactionId je null kada BankTransaction nije nastao (EXPIRED, ERROR pre upisa).
 */
public record BankCallback(
        String merchantId,
        String stan,
        Instant pspTimestamp,
        UUID paymentId,
        PaymentStatus status,
        UUID globalTransactionId,
        Instant acquirerTimestamp) {
}
