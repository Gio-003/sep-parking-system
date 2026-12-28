package com.example.parking_backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Slanje obaveštenja o isteku. Zakup mora biti duži od SMTP timeout-a, da druga instanca ne
 * preuzme red dok prva još šalje.
 */
@ConfigurationProperties(prefix = "parking.notices")
public record NoticeProperties(
        @DefaultValue("30s") Duration lease,
        @DefaultValue("50") int batchSize) {
}
