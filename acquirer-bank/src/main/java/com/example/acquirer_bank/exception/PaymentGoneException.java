package com.example.acquirer_bank.exception;

import org.springframework.http.HttpStatus;

/**
 * Forma više ne može da se koristi (istekla ili je pokušaj već iskorišćen): 410 Gone.
 * Nosi i URL za povratak na PSP, da kupac ne ostane zaglavljen na formi.
 */
public class PaymentGoneException extends BankException {

    private final String redirectUrl;

    public PaymentGoneException(String message, String redirectUrl) {
        super(HttpStatus.GONE, message);
        this.redirectUrl = redirectUrl;
    }

    public String getRedirectUrl() {
        return redirectUrl;
    }
}
