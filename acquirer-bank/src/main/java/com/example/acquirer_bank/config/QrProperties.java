package com.example.acquirer_bank.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Plaćanje IPS QR kodom.
 *
 * @param pageBaseUrl stranica banke sa QR kodom (bank-payment-form); PAYMENT_URL = pageBaseUrl + PAYMENT_ID
 * @param returnUrl   kuda se kupac vraća kad je QR plaćen ili istekao (qr-plugin); status je samo za prikaz
 * @param paymentCode šifra plaćanja (SF) u QR kodu: 221 = promet robe i usluga, finalna potrošnja
 * @param purpose     svrha plaćanja (S) u QR kodu, najviše 35 znakova
 */
@ConfigurationProperties(prefix = "bank.qr")
public record QrProperties(
        String pageBaseUrl,
        String returnUrl,
        @DefaultValue("221") String paymentCode,
        @DefaultValue("Plaćanje porudžbine") String purpose) {

    public QrProperties {
        if (pageBaseUrl == null || pageBaseUrl.isBlank()) {
            throw new IllegalStateException("Nije podešen bank.qr.page-base-url");
        }
        if (returnUrl == null || returnUrl.isBlank()) {
            throw new IllegalStateException("Nije podešen bank.qr.return-url");
        }
        pageBaseUrl = pageBaseUrl.endsWith("/") ? pageBaseUrl : pageBaseUrl + "/";
    }
}
