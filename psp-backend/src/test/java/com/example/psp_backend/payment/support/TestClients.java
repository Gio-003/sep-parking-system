package com.example.psp_backend.payment.support;

import com.example.psp_backend.model.Client;
import com.example.psp_backend.payment.transaction.PspTransaction;
import com.example.psp_backend.payment.transaction.TransactionStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/** Pomoćne metode za testove paketa payment. */
public final class TestClients {

    /** fiksno vreme u mikrosekundama (preciznost Postgres-a) */
    public static final Instant NOW = Instant.parse("2026-12-06T10:00:00.123456Z");

    private TestClients() {
    }

    public static Client client(String merchantId) {
        return Client.builder()
                .name("Prodavac " + merchantId)
                .merchantId(merchantId)
                .apiKeyHash("0".repeat(64))
                .email(merchantId.toLowerCase() + "@example.test")
                .successUrl("http://merchant.test/success")
                .failedUrl("http://merchant.test/failed")
                .errorUrl("http://merchant.test/error")
                .build();
    }

    public static PspTransaction.PspTransactionBuilder transaction(Client client, String merchantOrderId) {
        return PspTransaction.builder()
                .pspTransactionId(UUID.randomUUID())
                .client(client)
                .merchantOrderId(merchantOrderId)
                .merchantTimestamp(NOW.minusSeconds(5))
                .amount(new BigDecimal("250.00"))
                .currency("RSD")
                .status(TransactionStatus.INITIATED)
                .expiresAt(NOW.plus(15, ChronoUnit.MINUTES))
                .createdAt(NOW)
                .updatedAt(NOW);
    }
}
