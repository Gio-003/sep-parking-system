package com.example.acquirer_bank.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

/**
 * Podešavanja forme za plaćanje.
 *
 * @param ttl               koliko dugo je PAYMENT_URL važeći (expiresAt = kreiranje + ttl)
 * @param processingTimeout ako je pokušaj iskorišćen, a posle ovoliko vremena još nema ishoda
 *                          (BankTransaction), obrada se smatra neuspelom i status je ERROR
 * @param formBaseUrl       adresa Angular forme; PAYMENT_URL = formBaseUrl + PAYMENT_ID
 * @param formOrigins       origin-i sa kojih forma sme da zove /bank/pay/** (CORS)
 */
@ConfigurationProperties(prefix = "bank.payment")
public record PaymentProperties(
        @DefaultValue("15m") Duration ttl,
        @DefaultValue("2m") Duration processingTimeout,
        String formBaseUrl,
        @DefaultValue List<String> formOrigins) {

    public PaymentProperties {
        if (ttl.isNegative() || ttl.isZero()) {
            throw new IllegalStateException("bank.payment.ttl mora biti pozitivan");
        }
        if (processingTimeout.isNegative() || processingTimeout.isZero()) {
            throw new IllegalStateException("bank.payment.processing-timeout mora biti pozitivan");
        }
        if (formBaseUrl == null || formBaseUrl.isBlank()) {
            throw new IllegalStateException("Nije podešen bank.payment.form-base-url");
        }
        formBaseUrl = formBaseUrl.endsWith("/") ? formBaseUrl : formBaseUrl + "/";
        formOrigins = List.copyOf(formOrigins);
    }
}
