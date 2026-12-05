package com.example.card_plugin.security;

import org.springframework.boot.ssl.SslBundle;
import org.springframework.boot.ssl.SslOptions;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import java.security.GeneralSecurityException;

/**
 * TLS podešavanja za odlazne pozive banci ({@code /bank/api/**}): ključ i sertifikat plugina kao
 * klijentski sertifikat, truststore sa internim CA-om i provera nameConstraints.
 */
public record MtlsClientContext(SSLContext sslContext, SSLParameters sslParameters) {

    public static MtlsClientContext from(SslBundle bundle, CaNameConstraints constraints) {
        try {
            SSLContext context = SSLContext.getInstance(bundle.getProtocol());
            context.init(bundle.getManagers().getKeyManagers(),
                    ConstrainedTrustManager.wrap(bundle.getManagers().getTrustManagers(), constraints), null);
            SSLParameters parameters = context.getDefaultSSLParameters();
            SslOptions options = bundle.getOptions();
            if (options.getEnabledProtocols() != null) {
                parameters.setProtocols(options.getEnabledProtocols());
            }
            if (options.getCiphers() != null) {
                parameters.setCipherSuites(options.getCiphers());
            }
            return new MtlsClientContext(context, parameters);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("TLS kontekst za klijenta nije moguće napraviti", e);
        }
    }
}
