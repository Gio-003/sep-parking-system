package com.example.parking_backend.session;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Rezultat provere plaćanja sesije kod PSP-a po GLOBAL_TRANSACTION_ID-u.
 *
 * @param pspStatus status kod PSP-a; null kad PSP ne zna za transakciju
 * @param confirmed PSP potvrđuje uspešno plaćanje sa istim iznosom, valutom i transakcijom
 */
public record PaymentCheckView(
        String merchantOrderId,
        String globalTransactionId,
        String pspStatus,
        BigDecimal pspAmount,
        String pspCurrency,
        boolean confirmed,
        Instant checkedAt) {
}
