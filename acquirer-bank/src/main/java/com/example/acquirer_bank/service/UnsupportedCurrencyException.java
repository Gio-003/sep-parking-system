package com.example.acquirer_bank.service;

public class UnsupportedCurrencyException extends RuntimeException {

    public UnsupportedCurrencyException(String currency) {
        super("Valuta nije podržana: " + currency);
    }
}
