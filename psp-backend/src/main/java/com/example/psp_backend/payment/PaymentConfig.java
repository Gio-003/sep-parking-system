package com.example.psp_backend.payment;

import com.example.psp_backend.payment.plugin.PspPluginProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Konfiguracija PSP transakcija. Sve vezano za plaćanje je u paketu {@code payment};
 * postojeći paketi (login, admin, klijenti) se ne menjaju.
 */
@Configuration
@EnableConfigurationProperties(PspPluginProperties.class)
public class PaymentConfig {
}
