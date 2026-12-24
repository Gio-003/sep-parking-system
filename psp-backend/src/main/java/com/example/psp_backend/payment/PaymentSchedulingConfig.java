package com.example.psp_backend.payment;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Periodični poslovi plaćanja (istek transakcija, kasnije webhook-ovi); testovi ih isključuju. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "psp.scheduling.enabled", havingValue = "true", matchIfMissing = true)
class PaymentSchedulingConfig {
}
