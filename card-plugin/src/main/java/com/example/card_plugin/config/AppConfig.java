package com.example.card_plugin.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.Duration;

@Configuration
public class AppConfig {

    /**
     * Sve provere vremena (pspTimestamp, istek forme, reconciler) idu preko ovog sata, da bi
     * testovi mogli da ga pomeraju. Otkucava u mikrosekundama, koliko čuva Postgres i koliko
     * banka koristi za pspTimestamp: inače se vreme poslato banci i vreme pročitano iz baze
     * ne bi poklapali pri uparivanju callback-a.
     */
    @Bean
    public Clock clock() {
        return Clock.tick(Clock.systemUTC(), Duration.ofNanos(1_000));
    }
}
