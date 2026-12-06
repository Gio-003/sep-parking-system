package com.example.psp_backend.payment;

import com.example.psp_backend.payment.plugin.PspPluginProperties;
import com.example.psp_backend.payment.transaction.TransactionProperties;
import com.example.psp_backend.payment.webhook.WebhookProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.Duration;

/**
 * Konfiguracija PSP transakcija. Sve vezano za plaćanje je u paketu {@code payment};
 * postojeći paketi (login, admin, klijenti) se ne menjaju.
 */
@Configuration
@EnableConfigurationProperties({PspPluginProperties.class, TransactionProperties.class, WebhookProperties.class})
public class PaymentConfig {

    /** UTC sat koji kuca u mikrosekundama, kao preciznost Postgres-a (testovi ga zamenjuju) */
    @Bean
    @ConditionalOnMissingBean
    Clock clock() {
        return Clock.tick(Clock.systemUTC(), Duration.ofNanos(1_000));
    }
}
