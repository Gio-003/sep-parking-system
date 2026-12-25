package com.example.paypal_plugin.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Veza sa PSP Core-om.
 *
 * @param baseUrl           adresa Core-a za pozive server-server, npr. https://localhost:8443
 * @param publicUrl         adresa Core-a kako je vidi browser kupca (povratak posle plaćanja);
 *                          može da se razlikuje od baseUrl (npr. preko nginx-a)
 * @param connectTimeout    timeout za uspostavljanje veze
 * @param readTimeout       timeout za odgovor Core-a
 * @param notifyMaxAttempts koliko puta se status šalje pre nego što to preuzme reconciler
 * @param notifyBackoff     pauza pre drugog pokušaja; svaki sledeći čeka duplo duže
 */
@ConfigurationProperties(prefix = "paypal.core")
public record CoreProperties(
        String baseUrl,
        String publicUrl,
        @DefaultValue("2s") Duration connectTimeout,
        @DefaultValue("5s") Duration readTimeout,
        @DefaultValue("3") int notifyMaxAttempts,
        @DefaultValue("1s") Duration notifyBackoff) {

    public CoreProperties {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalStateException("Nije podešen paypal.core.base-url");
        }
        if (publicUrl == null || publicUrl.isBlank()) {
            throw new IllegalStateException("Nije podešen paypal.core.public-url");
        }
        if (!publicUrl.startsWith("http://") && !publicUrl.startsWith("https://")) {
            throw new IllegalStateException("paypal.core.public-url mora biti http(s) adresa");
        }
        if (notifyMaxAttempts < 1) {
            throw new IllegalStateException("paypal.core.notify-max-attempts mora biti >= 1");
        }
    }
}
