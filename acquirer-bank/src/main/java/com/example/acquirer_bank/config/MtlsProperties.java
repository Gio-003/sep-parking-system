package com.example.acquirer_bank.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

/**
 * mTLS za server-server API ({@code /bank/api/**}).
 * <p>
 * Glavni port (8082) služi formu i ne traži klijentski sertifikat. {@code /bank/api/**} je
 * dostupan samo na posebnom portu, na kome je klijentski sertifikat obavezan
 * ({@code client-auth=need}): TLS ne može da traži sertifikat po putanji, samo po portu.
 *
 * @param enabled        isključuje se samo u testovima koji ne podižu pravi server
 * @param port           mTLS port (0 = slučajan, za testove)
 * @param bundle         ime SSL bundle-a ({@code spring.ssl.bundle.jks.<ime>}) sa ključem banke
 *                       i truststore-om sa internim CA-om
 * @param allowedClients dozvoljeni CN-ovi klijentskih sertifikata; lanac do našeg CA-a nije
 *                       dovoljan, jer isti CA potpisuje i sertifikat same banke
 */
@ConfigurationProperties(prefix = "bank.mtls")
public record MtlsProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("9082") int port,
        @DefaultValue("bank") String bundle,
        @DefaultValue List<String> allowedClients) {

    public MtlsProperties {
        allowedClients = List.copyOf(allowedClients);
        if (enabled) {
            if (port < 0 || port > 65535) {
                throw new IllegalStateException("bank.mtls.port mora biti između 0 i 65535");
            }
            if (bundle == null || bundle.isBlank()) {
                throw new IllegalStateException("Nije podešen bank.mtls.bundle");
            }
            if (allowedClients.isEmpty() || allowedClients.stream().anyMatch(String::isBlank)) {
                throw new IllegalStateException("bank.mtls.allowed-clients mora imati bar jedan CN");
            }
        }
    }
}
