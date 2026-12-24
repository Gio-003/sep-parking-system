package com.example.psp_backend.payment.merchant;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** Telo POST /api/v1/transactions (docs/parking-psp-api.md, odeljak 1). */
public record InitTransactionRequest(
        @NotNull(message = "Obavezno polje")
        @Pattern(regexp = "[A-Za-z0-9._-]{1,64}", message = "Dozvoljeno je 1–64 znaka: A-Z a-z 0-9 . _ -")
        String merchantOrderId,

        @NotNull(message = "Obavezno polje")
        @DecimalMin(value = "0", inclusive = false, message = "Iznos mora biti veći od 0")
        @Digits(integer = 15, fraction = 2, message = "Iznos sme imati najviše 2 decimale")
        BigDecimal amount,

        @NotNull(message = "Obavezno polje")
        @Pattern(regexp = "RSD|EUR|USD|CHF", message = "Podržane valute su RSD, EUR, USD i CHF")
        String currency,

        /** sa zonom; vreme bez zone ne prolazi parsiranje (400) */
        @NotNull(message = "Obavezno polje")
        OffsetDateTime merchantTimestamp) {
}
