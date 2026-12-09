package com.example.parking_backend.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.Duration;

@Configuration
public class AppConfig {

    /**
     * Sve provere vremena (cena po dobu dana, početak i kraj sesije, istek, rok potpisa webhook-a)
     * idu preko ovog sata, da bi testovi mogli da ga pomeraju. Otkucava u mikrosekundama, koliko
     * čuva Postgres.
     */
    @Bean
    public Clock clock() {
        return Clock.tick(Clock.systemUTC(), Duration.ofNanos(1_000));
    }
}
