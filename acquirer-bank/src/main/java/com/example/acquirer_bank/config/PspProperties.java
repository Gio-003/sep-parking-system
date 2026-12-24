package com.example.acquirer_bank.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Veza sa PSP-om (card-plugin).
 *
 * @param callbackUrl         gde banka šalje ishod plaćanja (server-server)
 * @param returnUrl           gde se kupac vraća posle forme; status u ovom URL-u je samo za prikaz
 * @param callbackMaxAttempts koliko puta se callback pokušava pre odustajanja
 * @param callbackBackoff     pauza pre drugog pokušaja; svaki sledeći čeka duplo duže
 * @param callbackTimeout     timeout za konekciju i odgovor PSP-a
 */
@ConfigurationProperties(prefix = "bank.psp")
public record PspProperties(
        String callbackUrl,
        String returnUrl,
        @DefaultValue("3") int callbackMaxAttempts,
        @DefaultValue("1s") Duration callbackBackoff,
        @DefaultValue("5s") Duration callbackTimeout) {

    public PspProperties {
        if (callbackUrl == null || callbackUrl.isBlank()) {
            throw new IllegalStateException("Nije podešen bank.psp.callback-url");
        }
        if (returnUrl == null || returnUrl.isBlank()) {
            throw new IllegalStateException("Nije podešen bank.psp.return-url");
        }
        if (callbackMaxAttempts < 1) {
            throw new IllegalStateException("bank.psp.callback-max-attempts mora biti >= 1");
        }
    }
}
