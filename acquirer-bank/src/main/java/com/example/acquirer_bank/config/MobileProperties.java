package com.example.acquirer_bank.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

/**
 * Mobilna aplikacija banke (klijenti banke plaćaju IPS QR kodom).
 *
 * @param jwtSecret     tajna za JWT klijenata, najmanje 32 bajta; bez nje je prijava isključena (503)
 * @param devJwtSecret  samo profil dev: tajna kad {@code jwtSecret} nije postavljen (prazna env
 *                      varijabla iz docker-compose-a bi inače pregazila podrazumevanu vrednost)
 * @param tokenValidity koliko važi prijava
 * @param origins       origin-i mobilne aplikacije (CORS)
 * @param seedPassword  lozinka test klijenata iz seed-a (samo za razvoj); bez nje se ne prave
 */
@ConfigurationProperties(prefix = "bank.mobile")
public record MobileProperties(
        String jwtSecret,
        String devJwtSecret,
        @DefaultValue("30m") Duration tokenValidity,
        @DefaultValue List<String> origins,
        String seedPassword) {

    static final int MIN_SECRET_BYTES = 32;

    public MobileProperties {
        if (jwtSecret == null || jwtSecret.isBlank()) {
            jwtSecret = devJwtSecret;
        }
        if (jwtSecret != null && !jwtSecret.isBlank()
                && jwtSecret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("bank.mobile.jwt-secret mora imati bar " + MIN_SECRET_BYTES + " bajta");
        }
        origins = List.copyOf(origins);
    }

    public boolean loginEnabled() {
        return jwtSecret != null && !jwtSecret.isBlank();
    }

    @Override
    public String toString() {
        return "MobileProperties[jwtSecret=***, tokenValidity=" + tokenValidity + ", origins=" + origins + "]";
    }
}
