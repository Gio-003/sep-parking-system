package com.example.qr_plugin.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

/** (a) Init od PSP Core-a: {@code POST /qr/api/payments}. */
public record InitPaymentRequest(
        @NotNull UUID pspTransactionId,
        @NotBlank @Size(max = 64) String pspMerchantId,
        @NotNull @DecimalMin(value = "0.01", message = "Iznos mora biti pozitivan")
        @Digits(integer = 15, fraction = 2, message = "Iznos sme imati najviše 2 decimale") BigDecimal amount,
        @NotNull @Pattern(regexp = "^[A-Z]{3}$", message = "Valuta mora biti ISO 4217 kod, npr. RSD") String currency,
        @NotNull @Valid Config config) {

    /** Sadržaj {@code ClientPaymentMethod.configJson} za QR (bankin MERCHANT_ID, isto kao za CARD). */
    public record Config(@NotBlank @Size(max = 64) String acquirerMerchantId) {
    }
}
