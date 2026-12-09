package com.example.parking_backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Usklađivanje porudžbina sa PSP-om kad webhook kasni (docs/parking-psp-api.md, odeljak 4).
 *
 * @param statusCheckAfter   porudžbina bez ishoda starija od ovoga se proverava upitom statusa
 * @param statusRecheckEvery najmanji razmak između dva upita za istu porudžbinu
 * @param abandonAfter       porudžbina koju PSP ne zna (init nije stigao) posle ovoga ide u FAILED
 * @param reconcileMaxAge    starije porudžbine bez ishoda se više ne proveravaju same (npr. PSP javlja
 *                           iznos koji se ne poklapa): ostaju za ručnu proveru, uz grešku u logu
 */
@ConfigurationProperties(prefix = "parking.payments")
public record PaymentProperties(
        @DefaultValue("1m") Duration statusCheckAfter,
        @DefaultValue("1m") Duration statusRecheckEvery,
        @DefaultValue("30m") Duration abandonAfter,
        @DefaultValue("24h") Duration reconcileMaxAge) {

    public PaymentProperties {
        if (abandonAfter.compareTo(statusCheckAfter) <= 0) {
            throw new IllegalStateException("parking.payments.abandon-after mora biti duže od status-check-after");
        }
        if (reconcileMaxAge.compareTo(abandonAfter) <= 0) {
            throw new IllegalStateException("parking.payments.reconcile-max-age mora biti duže od abandon-after");
        }
    }
}
