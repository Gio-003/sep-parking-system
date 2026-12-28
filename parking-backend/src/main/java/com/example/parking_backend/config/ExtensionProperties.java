package com.example.parking_backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Rok za kasnu potvrdu produženja (dizajn: 20 min od pokretanja). PENDING starije od toga se
 * jednom pita kod PSP-a, pa zatvara. Podešava se sa {@code parking.extension.late-confirmation-window}
 * (alias {@code parking.extensions.late-confirm-after}).
 */
@ConfigurationProperties(prefix = "parking.extensions")
public record ExtensionProperties(
        @DefaultValue("20m") Duration lateConfirmAfter) {
}
