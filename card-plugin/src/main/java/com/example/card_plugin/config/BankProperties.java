package com.example.card_plugin.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Veza sa acquirer bankom.
 *
 * @param baseUrl        adresa banke, npr. http://localhost:8082 (putanje /bank/api/** se dodaju)
 * @param connectTimeout timeout za uspostavljanje veze
 * @param readTimeout    timeout za odgovor banke
 */
@ConfigurationProperties(prefix = "card.bank")
public record BankProperties(
        String baseUrl,
        @DefaultValue("2s") Duration connectTimeout,
        @DefaultValue("5s") Duration readTimeout) {

    public BankProperties {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalStateException("Nije podešen card.bank.base-url");
        }
    }
}
