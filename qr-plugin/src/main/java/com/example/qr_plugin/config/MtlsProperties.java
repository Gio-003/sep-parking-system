package com.example.qr_plugin.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * mTLS prema acquirer banci: pozivi banci ({@code qr.bank.base-url}) idu preko HTTPS-a sa
 * klijentskim sertifikatom plugina (CN=qr-plugin), a sertifikat banke mora biti od internog CA-a.
 * Plugin nema dolazni mTLS port, jer banka za QR ne šalje callback (plugin sam proverava status).
 *
 * @param enabled isključuje se samo u testovima
 * @param bundle  ime SSL bundle-a ({@code spring.ssl.bundle.jks.<ime>}) sa ključem plugina i
 *                truststore-om sa internim CA-om
 */
@ConfigurationProperties(prefix = "qr.mtls")
public record MtlsProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("plugin") String bundle) {

    public MtlsProperties {
        if (enabled && (bundle == null || bundle.isBlank())) {
            throw new IllegalStateException("Nije podešen qr.mtls.bundle");
        }
    }
}
