package com.example.psp_backend.payment.transaction;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.net.URI;
import java.time.Duration;
import java.util.UUID;

/**
 * {@code psp.transactions.*}:
 * <ul>
 *   <li>{@code checkout-url}: adresa psp-checkout stranice; {@code paymentPageUrl} je
 *       {@code checkout-url + "/" + pspTransactionId}</li>
 *   <li>{@code selection-timeout}: rok da kupac izabere način plaćanja (posle toga EXPIRED)</li>
 * </ul>
 */
@ConfigurationProperties("psp.transactions")
public record TransactionProperties(
        @DefaultValue("https://localhost:4202/checkout") String checkoutUrl,
        @DefaultValue("15m") Duration selectionTimeout) {

    public TransactionProperties {
        URI uri;
        try {
            uri = URI.create(checkoutUrl);
        } catch (IllegalArgumentException e) {
            uri = null;
        }
        if (uri == null || uri.getHost() == null
                || !("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))) {
            throw new IllegalStateException("psp.transactions.checkout-url mora biti apsolutna http(s) adresa");
        }
        if (selectionTimeout.isNegative() || selectionTimeout.isZero()) {
            throw new IllegalStateException("psp.transactions.selection-timeout mora biti pozitivan");
        }
        checkoutUrl = checkoutUrl.endsWith("/") ? checkoutUrl.substring(0, checkoutUrl.length() - 1) : checkoutUrl;
    }

    public String paymentPageUrl(UUID pspTransactionId) {
        return checkoutUrl + "/" + pspTransactionId;
    }
}
