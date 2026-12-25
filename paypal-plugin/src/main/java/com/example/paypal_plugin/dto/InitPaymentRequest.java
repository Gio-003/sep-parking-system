package com.example.paypal_plugin.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.UUID;

public record InitPaymentRequest(
        @NotNull UUID pspTransactionId,
        @NotBlank @Size(max = 64) String pspMerchantId,
        @NotNull @DecimalMin("0.01") @Digits(integer = 15, fraction = 2) BigDecimal amount,
        @NotNull @Pattern(regexp = "^[A-Z]{3}$") String currency,
        @Valid Config config) {

    public record Config(@Size(max = 32) String paypalMerchantId) {
    }
}
