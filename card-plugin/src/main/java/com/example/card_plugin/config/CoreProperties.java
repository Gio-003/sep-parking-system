package com.example.card_plugin.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Veza sa PSP Core-om.
 *
 * @param baseUrl           adresa Core-a, npr. http://localhost:8080
 * @param connectTimeout    timeout za uspostavljanje veze
 * @param readTimeout       timeout za odgovor Core-a
 * @param notifyMaxAttempts koliko puta se status šalje pre nego što to preuzme reconciler
 * @param notifyBackoff     pauza pre drugog pokušaja; svaki sledeći čeka duplo duže
 */
@ConfigurationProperties(prefix = "card.core")
public record CoreProperties(
        String baseUrl,
        @DefaultValue("2s") Duration connectTimeout,
        @DefaultValue("5s") Duration readTimeout,
        @DefaultValue("3") int notifyMaxAttempts,
        @DefaultValue("1s") Duration notifyBackoff) {

    public CoreProperties {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalStateException("Nije podešen card.core.base-url");
        }
        if (notifyMaxAttempts < 1) {
            throw new IllegalStateException("card.core.notify-max-attempts mora biti >= 1");
        }
    }
}
