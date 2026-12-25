package com.example.paypal_plugin.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;

/**
 * PayPal REST API. {@code rates} je broj jedinica valute za 1 EUR, za valute koje PayPal ne prima
 * (npr. {@code paypal.api.rates.RSD=117.0}).
 */
@ConfigurationProperties(prefix = "paypal.api")
public record PayPalProperties(
        String baseUrl,
        String clientId,
        String clientSecret,
        String publicUrl,
        Map<String, BigDecimal> rates,
        @DefaultValue("3s") Duration connectTimeout,
        @DefaultValue("15s") Duration readTimeout,
        @DefaultValue("15m") Duration paymentTtl) {

    public PayPalProperties {
        if (baseUrl == null || baseUrl.isBlank() || publicUrl == null || publicUrl.isBlank()) {
            throw new IllegalStateException("Nisu podešeni paypal.api.base-url i paypal.api.public-url");
        }
        if (clientId == null || clientId.isBlank() || clientSecret == null || clientSecret.isBlank()) {
            throw new IllegalStateException("Nisu podešeni PAYPAL_CLIENT_ID i PAYPAL_CLIENT_SECRET");
        }
        rates = rates == null ? Map.of() : Map.copyOf(rates);
    }

    @Override
    public String toString() {
        return "PayPalProperties[baseUrl=" + baseUrl + ", clientSecret=***]";
    }
}
