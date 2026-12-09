package com.example.parking_backend.payment;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Veza sa PSP-om (docs/parking-psp-api.md). Pristupni podaci su opcioni da bi aplikacija mogla da
 * se pokrene i pre registracije u PSP-u (pregled zona, vozila); bez njih plaćanje vraća 503, a
 * webhook 401.
 *
 * @param baseUrl            adresa PSP-a, npr. https://localhost:8443
 * @param sslBundle          SSL bundle čiji truststore proverava sertifikat PSP-a (interni CA);
 *                           prazno = podrazumevani JDK truststore (testovi)
 * @param merchantId         {@code X-Merchant-Id} (MRC-...)
 * @param apiKey             {@code X-Api-Key}; nikad se ne loguje
 * @param webhookSecret      tajna za proveru {@code X-PSP-Signature}; nikad se ne loguje
 * @param signatureTolerance najveće odstupanje {@code t} iz potpisa od trenutnog vremena
 */
@ConfigurationProperties(prefix = "parking.psp")
public record PspProperties(
        String baseUrl,
        String merchantId,
        String apiKey,
        String webhookSecret,
        String sslBundle,
        @DefaultValue("3s") Duration connectTimeout,
        @DefaultValue("10s") Duration readTimeout,
        @DefaultValue("5m") Duration signatureTolerance) {

    public PspProperties {
        if (baseUrl == null || !(baseUrl.startsWith("http://") || baseUrl.startsWith("https://"))) {
            throw new IllegalStateException("parking.psp.base-url mora biti http(s) adresa");
        }
        baseUrl = baseUrl.replaceAll("/+$", "");
    }

    public boolean hasCredentials() {
        return merchantId != null && !merchantId.isBlank() && apiKey != null && !apiKey.isBlank();
    }

    public boolean hasWebhookSecret() {
        return webhookSecret != null && !webhookSecret.isBlank();
    }
}
