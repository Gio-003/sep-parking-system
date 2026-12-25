package com.example.paypal_plugin.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Zajednička tajna za {@code X-Internal-Token} između PSP Core-a i plugina (u oba smera).
 * Važi samo za KT1; za KO se veza plugin ↔ Core prebacuje na mTLS.
 * Aplikacija ne startuje sa praznim ili kratkim tokenom.
 */
@ConfigurationProperties(prefix = "paypal.security")
public record InternalAuthProperties(String internalToken) {

    public static final int MIN_TOKEN_LENGTH = 32;

    public InternalAuthProperties {
        if (internalToken == null || internalToken.isBlank()) {
            throw new IllegalStateException(
                    "Nije podešen paypal.security.internal-token (PSP_INTERNAL_TOKEN)");
        }
        if (internalToken.length() < MIN_TOKEN_LENGTH) {
            throw new IllegalStateException("paypal.security.internal-token mora imati najmanje "
                    + MIN_TOKEN_LENGTH + " karaktera");
        }
    }

    // token ne sme da završi u logu preko toString()
    @Override
    public String toString() {
        return "InternalAuthProperties[internalToken=***]";
    }
}
