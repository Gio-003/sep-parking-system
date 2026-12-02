package com.example.acquirer_bank.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Tajni ključevi banke. Učitavaju se iz env varijabli (BANK_PAN_HMAC_KEY, BANK_CVK).
 * Proverava se pri pokretanju: aplikacija ne startuje sa praznim, kratkim ili istim ključevima.
 */
@ConfigurationProperties(prefix = "bank.security")
public record BankSecurityProperties(String panHmacKey, String cvk) {

    private static final int MIN_KEY_LENGTH = 32;

    public BankSecurityProperties {
        requireKey(panHmacKey, "bank.security.pan-hmac-key (BANK_PAN_HMAC_KEY)");
        requireKey(cvk, "bank.security.cvk (BANK_CVK)");
        if (panHmacKey.equals(cvk)) {
            throw new IllegalStateException("PAN HMAC ključ i CVK moraju biti različiti ključevi");
        }
    }

    private static void requireKey(String key, String name) {
        if (key == null || key.isBlank()) {
            throw new IllegalStateException("Nije podešen ključ " + name);
        }
        if (key.length() < MIN_KEY_LENGTH) {
            throw new IllegalStateException("Ključ " + name + " mora imati najmanje "
                    + MIN_KEY_LENGTH + " karaktera");
        }
    }

    // ključevi ne smeju da završe u logu preko toString()
    @Override
    public String toString() {
        return "BankSecurityProperties[panHmacKey=***, cvk=***]";
    }
}
