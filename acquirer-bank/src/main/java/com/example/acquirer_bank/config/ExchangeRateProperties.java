package com.example.acquirer_bank.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Fiksna kursna lista: koliko jedinica bankine valute (RSD) vredi 1 jedinica strane valute.
 * Primer: bank.exchange.rates.EUR=117.15
 */
@ConfigurationProperties(prefix = "bank.exchange")
public record ExchangeRateProperties(Map<String, BigDecimal> rates) {

    public ExchangeRateProperties {
        rates = rates == null ? Map.of() : Map.copyOf(rates);
        rates.forEach((currency, rate) -> {
            if (rate == null || rate.signum() <= 0) {
                throw new IllegalStateException("Kurs za " + currency + " mora biti pozitivan");
            }
        });
    }
}
