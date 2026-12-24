package com.example.psp_backend.payment.method;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * {@code ClientPaymentMethod.configJson} za načine plaćanja preko acquirer banke (CARD i QR):
 * bankin MERCHANT_ID prodavca. Core ga šalje plugin-u u svakom init-u ({@code config.acquirerMerchantId}).
 */
public record AcquirerMethodConfig(
        @NotNull(message = "Obavezno polje")
        @Pattern(regexp = "[A-Za-z0-9._-]{1,64}", message = "Dozvoljeno je 1–64 znaka: A-Z a-z 0-9 . _ -")
        String acquirerMerchantId) {
}
