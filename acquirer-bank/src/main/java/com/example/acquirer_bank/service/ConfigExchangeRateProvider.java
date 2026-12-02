package com.example.acquirer_bank.service;

import com.example.acquirer_bank.config.BankProperties;
import com.example.acquirer_bank.config.ExchangeRateProperties;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.Objects;

/** Kursevi iz konfiguracije (bank.exchange.rates.*). */
@Service
public class ConfigExchangeRateProvider implements ExchangeRateProvider {

    private static final int SCALE = 2;

    private final String bankCurrency;
    private final Map<String, BigDecimal> rates;

    public ConfigExchangeRateProvider(BankProperties bank, ExchangeRateProperties exchange) {
        this.bankCurrency = bank.currency();
        this.rates = exchange.rates();
    }

    @Override
    public BigDecimal toBankCurrency(BigDecimal amount, String currency) {
        Objects.requireNonNull(amount, "amount");
        if (bankCurrency.equals(currency)) {
            return amount.setScale(SCALE, RoundingMode.HALF_UP);
        }
        BigDecimal rate = rates.get(currency);
        if (rate == null) {
            throw new UnsupportedCurrencyException(currency);
        }
        return amount.multiply(rate).setScale(SCALE, RoundingMode.HALF_UP);
    }
}
