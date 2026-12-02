package com.example.acquirer_bank.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.time.Clock;
import java.time.Duration;

@Configuration
@EnableAsync
public class AppConfig implements WebMvcConfigurer {

    private final PaymentProperties paymentProperties;

    public AppConfig(PaymentProperties paymentProperties) {
        this.paymentProperties = paymentProperties;
    }

    /**
     * Sve provere vremena (istek forme, istek kartice) idu preko ovog sata, da bi testovi mogli
     * da ga pomeraju. Otkucava u mikrosekundama, koliko čuva Postgres: inače bi vreme u odgovoru
     * ili callback-u (nanosekunde) odstupalo od istog vremena pročitanog iz baze kasnije.
     */
    @Bean
    public Clock clock() {
        return Clock.tick(Clock.systemDefaultZone(), Duration.ofNanos(1_000));
    }

    /** Samo forma (browser) zove /bank/pay/**; /bank/api/** zove card-plugin server-server, bez CORS-a. */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        if (paymentProperties.formOrigins().isEmpty()) {
            return;
        }
        registry.addMapping("/bank/pay/**")
                .allowedOrigins(paymentProperties.formOrigins().toArray(String[]::new))
                .allowedMethods("GET", "POST")
                .allowedHeaders("Content-Type");
    }
}
