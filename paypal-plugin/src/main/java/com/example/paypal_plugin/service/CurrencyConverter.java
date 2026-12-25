package com.example.paypal_plugin.service;

import com.example.paypal_plugin.config.PayPalProperties;
import com.example.paypal_plugin.exception.PayPalPluginException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Set;

/** PayPal ne prima RSD: takvi iznosi se preračunavaju u EUR po kursu iz konfiguracije. */
@Component
public class CurrencyConverter {

    private static final Set<String> DIRECT = Set.of("EUR", "USD", "CHF");

    private final PayPalProperties properties;

    public CurrencyConverter(PayPalProperties properties) {
        this.properties = properties;
    }

    /** @param rate jedinica izvorne valute za 1 EUR; null ako konverzije nema */
    public record Converted(BigDecimal amount, String currency, BigDecimal rate) {
    }

    public Converted convert(BigDecimal amount, String currency) {
        if (DIRECT.contains(currency)) {
            return new Converted(amount.setScale(2, RoundingMode.UNNECESSARY), currency, null);
        }
        BigDecimal rate = properties.rates().get(currency);
        if (rate == null || rate.signum() <= 0) {
            throw new PayPalPluginException(HttpStatus.BAD_REQUEST, "Valuta nije podržana: " + currency);
        }
        BigDecimal converted = amount.divide(rate, 2, RoundingMode.HALF_UP);
        if (converted.signum() == 0) {
            throw new PayPalPluginException(HttpStatus.BAD_REQUEST, "Iznos je premali za PayPal");
        }
        return new Converted(converted, "EUR", rate);
    }
}
