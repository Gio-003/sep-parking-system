package com.example.acquirer_bank.service;

import java.math.BigDecimal;

/**
 * Konverzija iznosa u valutu u kojoj banka vodi račune.
 * Za KT1 postoji samo implementacija sa fiksnom tabelom ({@link ConfigExchangeRateProvider});
 * pravi API kursne liste se kasnije dodaje kao nova implementacija ovog interfejsa.
 */
public interface ExchangeRateProvider {

    /**
     * @return iznos u bankinoj valuti, zaokružen na 2 decimale (HALF_UP)
     * @throws UnsupportedCurrencyException ako za valutu ne postoji kurs
     */
    BigDecimal toBankCurrency(BigDecimal amount, String currency);
}
