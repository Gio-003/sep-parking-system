package com.example.acquirer_bank.service;

import com.example.acquirer_bank.config.BankProperties;
import com.example.acquirer_bank.config.ExchangeRateProperties;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConfigExchangeRateProviderTest {

    private final ExchangeRateProvider provider = new ConfigExchangeRateProvider(
            new BankProperties("RSD", "265"),
            new ExchangeRateProperties(Map.of("EUR", new BigDecimal("117.1500"))));

    @Test
    void bankCurrencyIsNotConverted() {
        assertThat(provider.toBankCurrency(new BigDecimal("250"), "RSD")).isEqualByComparingTo("250.00");
    }

    @Test
    void foreignCurrencyIsConvertedAndRoundedHalfUp() {
        // 2.50 * 117.15 = 292.875 -> 292.88
        assertThat(provider.toBankCurrency(new BigDecimal("2.50"), "EUR"))
                .isEqualByComparingTo("292.88")
                .hasScaleOf(2);
    }

    @Test
    void unknownCurrencyIsRejected() {
        assertThatThrownBy(() -> provider.toBankCurrency(BigDecimal.ONE, "JPY"))
                .isInstanceOf(UnsupportedCurrencyException.class);
    }

    @Test
    void nonPositiveRatesAreRejectedAtStartup() {
        assertThatThrownBy(() -> new ExchangeRateProperties(Map.of("EUR", BigDecimal.ZERO)))
                .isInstanceOf(IllegalStateException.class);
    }
}
