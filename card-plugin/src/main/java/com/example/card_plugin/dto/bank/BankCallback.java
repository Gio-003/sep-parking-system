package com.example.card_plugin.dto.bank;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/**
 * Callback banke ({@code POST /card/callbacks/bank}). Služi samo kao okidač: plugin iz njega
 * uzima ključ za uparivanje (merchantId + STAN + pspTimestamp, i paymentId), a status uvek
 * potvrđuje upitom banci. {@code status}, {@code globalTransactionId} i {@code acquirerTimestamp}
 * se samo loguju.
 */
public record BankCallback(
        @NotBlank @Size(max = 64) String merchantId,
        @NotBlank @Size(max = 32) String stan,
        @NotNull Instant pspTimestamp,
        UUID paymentId,
        BankPaymentStatus status,
        UUID globalTransactionId,
        Instant acquirerTimestamp) {
}
