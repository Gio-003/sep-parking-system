package com.example.parking_backend.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * JWT za korisnike parkinga (HS512).
 *
 * @param secret   tajna za potpis, najmanje 64 bajta (zahtev HS512); iz env-a, nikad iz koda
 * @param validity koliko token važi
 * @param issuer   izdavalac ({@code iss}); token drugog izdavaoca se odbija
 */
@ConfigurationProperties(prefix = "parking.jwt")
public record JwtProperties(
        String secret,
        @DefaultValue("60m") Duration validity,
        @DefaultValue("parking-backend") String issuer) {

    static final int MIN_SECRET_BYTES = 64;

    public JwtProperties {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("parking.jwt.secret (PARKING_JWT_SECRET) mora imati bar "
                    + MIN_SECRET_BYTES + " bajta; napraviti sa: openssl rand -base64 64");
        }
        if (validity.isNegative() || validity.isZero()) {
            throw new IllegalStateException("parking.jwt.validity mora biti pozitivno");
        }
    }
}
