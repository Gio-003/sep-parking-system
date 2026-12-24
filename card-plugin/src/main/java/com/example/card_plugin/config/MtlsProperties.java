package com.example.card_plugin.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

/**
 * mTLS između plugina i acquirer banke.
 * <p>
 * Dolazno: callback banke ({@code /card/callbacks/**}) je dostupan samo na posebnom HTTPS portu,
 * na kome je klijentski sertifikat obavezan ({@code client-auth=need}). Glavni port (8083) ostaje
 * za PSP Core ({@code /card/api/**}, X-Internal-Token) i browser kupca ({@code /card/return}).
 * TLS traži sertifikat po portu, ne po putanji, zato je callback na zasebnom portu.
 * <p>
 * Odlazno: pozivi banci ({@code card.bank.base-url}) idu preko HTTPS-a sa sertifikatom plugina.
 *
 * @param enabled        isključuje se samo u testovima koji ne podižu pravi server
 * @param port           mTLS port (0 = slučajan, za testove)
 * @param bundle         ime SSL bundle-a ({@code spring.ssl.bundle.jks.<ime>}) sa ključem plugina
 *                       i truststore-om sa internim CA-om
 * @param allowedClients dozvoljeni CN-ovi klijentskih sertifikata; lanac do našeg CA-a nije
 *                       dovoljan, jer isti CA potpisuje i sertifikat samog plugina
 */
@ConfigurationProperties(prefix = "card.mtls")
public record MtlsProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("9083") int port,
        @DefaultValue("plugin") String bundle,
        @DefaultValue List<String> allowedClients) {

    public MtlsProperties {
        allowedClients = List.copyOf(allowedClients);
        if (enabled) {
            if (port < 0 || port > 65535) {
                throw new IllegalStateException("card.mtls.port mora biti između 0 i 65535");
            }
            if (bundle == null || bundle.isBlank()) {
                throw new IllegalStateException("Nije podešen card.mtls.bundle");
            }
            if (allowedClients.isEmpty() || allowedClients.stream().anyMatch(String::isBlank)) {
                throw new IllegalStateException("card.mtls.allowed-clients mora imati bar jedan CN");
            }
        }
    }
}
