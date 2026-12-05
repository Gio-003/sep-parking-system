package com.example.acquirer_bank.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param merchantId bankin MERCHANT_ID računa prodavca (parking servis) iz seed-a
 */
@ConfigurationProperties(prefix = "bank.seed")
public record SeedProperties(String merchantId) {
}
