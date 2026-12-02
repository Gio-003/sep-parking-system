package com.example.acquirer_bank.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;

/** Zahtev card-plugin-a za novu formu (MERCHANT_ID, AMOUNT, CURRENCY, STAN, PSP_TIMESTAMP). */
public record CreatePaymentRequest(
        @NotBlank @Size(max = 64) String merchantId,
        @NotNull @DecimalMin(value = "0.01", message = "Iznos mora biti pozitivan")
        @Digits(integer = 15, fraction = 2, message = "Iznos sme imati najviše 2 decimale") BigDecimal amount,
        @NotNull @Pattern(regexp = "^[A-Z]{3}$", message = "Valuta mora biti ISO 4217 kod, npr. RSD") String currency,
        @NotNull @Pattern(regexp = "^\\d{1,32}$", message = "STAN mora imati 1-32 cifre") String stan,
        @NotNull Instant pspTimestamp) {
}
