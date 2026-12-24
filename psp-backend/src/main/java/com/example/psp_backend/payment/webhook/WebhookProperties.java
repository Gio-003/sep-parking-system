package com.example.psp_backend.payment.webhook;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

/**
 * {@code psp.webhook.*} (ključ za tajne, {@code psp.webhook.key}, čita WebhookSecretCipher).
 *
 * @param allowPrivateHosts    dozvoli loopback/privatne/link-local adrese (samo dev profil)
 * @param timeout              ukupan rok jednog slanja (konekcija + odgovor)
 * @param poolSize             koliko slanja istovremeno, za sve klijente
 * @param maxInFlightPerClient koliko slanja istovremeno za jednog klijenta (izolacija)
 * @param retryDelays          pauze pre ponovnih slanja; pokušaja ima {@code retryDelays.size() + 1}
 * @param lease                koliko je preuzeta isporuka rezervisana za instancu koja šalje
 * @param batchSize            najviše isporuka po jednom preuzimanju
 */
@ConfigurationProperties("psp.webhook")
public record WebhookProperties(
        @DefaultValue("false") boolean allowPrivateHosts,
        @DefaultValue("5s") Duration timeout,
        @DefaultValue("8") int poolSize,
        @DefaultValue("2") int maxInFlightPerClient,
        @DefaultValue({"30s", "1m", "2m", "4m", "8m", "16m", "32m", "1h", "1h", "1h"}) List<Duration> retryDelays,
        @DefaultValue("60s") Duration lease,
        @DefaultValue("50") int batchSize) {

    public WebhookProperties {
        if (poolSize < 1 || maxInFlightPerClient < 1 || batchSize < 1) {
            throw new IllegalStateException("psp.webhook: pool-size, max-in-flight-per-client i batch-size moraju biti >= 1");
        }
        if (timeout.isNegative() || timeout.isZero() || lease.compareTo(timeout.multipliedBy(2)) < 0) {
            throw new IllegalStateException("psp.webhook: timeout mora biti pozitivan, a lease bar dvostruko duži");
        }
        retryDelays = List.copyOf(retryDelays);
    }

    public int maxAttempts() {
        return retryDelays.size() + 1;
    }
}
