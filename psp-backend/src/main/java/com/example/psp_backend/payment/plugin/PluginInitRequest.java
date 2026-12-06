package com.example.psp_backend.payment.plugin;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * (a) init: Core → plugin, {@code POST {pluginUrl}/api/payments} (docs/card-plugin-api.md).
 * {@code config} je {@code ClientPaymentMethod.configJson} te metode.
 */
public record PluginInitRequest(UUID pspTransactionId, String pspMerchantId, BigDecimal amount, String currency,
                                Object config) {
}
