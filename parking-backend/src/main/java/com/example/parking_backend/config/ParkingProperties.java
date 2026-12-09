package com.example.parking_backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.ZoneId;
import java.util.List;

/**
 * Opšta podešavanja parkinga.
 *
 * @param zoneId vremenska zona u kojoj važe radno vreme naplate i cenovnik po dobu dana
 * @param cors   origin-i parking frontend-a kojima je dozvoljen pristup API-ju
 */
@ConfigurationProperties(prefix = "parking")
public record ParkingProperties(
        @DefaultValue("Europe/Belgrade") ZoneId zoneId,
        @DefaultValue Cors cors) {

    public record Cors(@DefaultValue("http://localhost:4203") List<String> allowedOrigins) {
    }
}
