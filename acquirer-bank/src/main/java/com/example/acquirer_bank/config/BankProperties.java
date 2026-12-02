package com.example.acquirer_bank.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Opšta podešavanja banke.
 *
 * @param currency valuta u kojoj banka vodi račune (za KT1: RSD)
 * @param code     šifra banke, prve 3 cifre broja računa
 */
@ConfigurationProperties(prefix = "bank")
public record BankProperties(String currency, String code) {

    public BankProperties {
        if (currency == null || !currency.matches("[A-Z]{3}")) {
            throw new IllegalStateException("bank.currency mora biti ISO 4217 kod, npr. RSD");
        }
        if (code == null || !code.matches("\\d{3}")) {
            throw new IllegalStateException("bank.code mora imati tačno 3 cifre");
        }
    }
}
