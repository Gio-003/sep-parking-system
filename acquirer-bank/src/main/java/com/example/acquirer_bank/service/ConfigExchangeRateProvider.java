package com.example.acquirer_bank.service;

import com.example.acquirer_bank.config.BankProperties;
import com.example.acquirer_bank.config.ExchangeRateProperties;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Map;

/** Kursevi iz konfiguracije (bank.exchange.rates.*). */
@Service
public class ConfigExchangeRateProvider implements ExchangeRateProvider {

    private final String bankCurrency;
    private final Map<String, BigDecimal> rates;

    public ConfigExchangeRateProvider(BankProperties bank, ExchangeRateProperties exchange) {
        this.bankCurrency = bank.currency();
        this.rates = exchange.rates();
    }

    @Override
    public BigDecimal rateFor(String currency) {
        if (bankCurrency.equals(currency)) {
            return BigDecimal.ONE;
        }
        BigDecimal rate = currency == null ? null : rates.get(currency);
        if (rate == null) {
            throw new UnsupportedCurrencyException(currency);
        }
        return rate;
    }
}
