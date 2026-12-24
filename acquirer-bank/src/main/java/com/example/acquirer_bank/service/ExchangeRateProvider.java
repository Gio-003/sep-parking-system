package com.example.acquirer_bank.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Konverzija iznosa u valutu u kojoj banka vodi račune.
 * Za KT1 postoji samo implementacija sa fiksnom tabelom ({@link ConfigExchangeRateProvider});
 * pravi API kursne liste se kasnije dodaje kao nova implementacija ovog interfejsa.
 */
public interface ExchangeRateProvider {

    /** Broj decimala iznosa u bankinoj valuti. */
    int SCALE = 2;

    /**
     * @return koliko jedinica bankine valute vredi 1 jedinica {@code currency}
     *         (1 za samu bankinu valutu)
     * @throws UnsupportedCurrencyException ako za valutu ne postoji kurs
     */
    BigDecimal rateFor(String currency);

    /**
     * @return iznos u bankinoj valuti, zaokružen na 2 decimale (HALF_UP)
     * @throws UnsupportedCurrencyException ako za valutu ne postoji kurs
     */
    default BigDecimal toBankCurrency(BigDecimal amount, String currency) {
        return convert(amount, rateFor(currency));
    }

    /** Iznos pomnožen kursom, zaokružen na 2 decimale (HALF_UP). */
    static BigDecimal convert(BigDecimal amount, BigDecimal rate) {
        return amount.multiply(rate).setScale(SCALE, RoundingMode.HALF_UP);
    }
}
