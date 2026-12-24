package com.example.psp_backend.payment.checkout;

import com.example.psp_backend.payment.transaction.TransactionProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.net.URI;

/**
 * CORS za psp-checkout: origin se izvodi iz {@code psp.transactions.checkout-url}. Registruje se
 * pre WebConfig-a (dashboard, {@code /**}), jer se primenjuje prvo poklapanje putanje.
 * Bez kolačića (allowCredentials=false).
 */
@Configuration
@Order(Ordered.HIGHEST_PRECEDENCE)
class CheckoutCorsConfig implements WebMvcConfigurer {

    private final String origin;

    CheckoutCorsConfig(TransactionProperties properties) {
        URI uri = URI.create(properties.checkoutUrl());
        this.origin = uri.getScheme() + "://" + uri.getHost() + (uri.getPort() == -1 ? "" : ":" + uri.getPort());
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/checkout/api/**")
                .allowedOrigins(origin)
                .allowedMethods("GET", "POST")
                .allowedHeaders("Content-Type")
                .allowCredentials(false)
                .maxAge(3600);
    }
}
