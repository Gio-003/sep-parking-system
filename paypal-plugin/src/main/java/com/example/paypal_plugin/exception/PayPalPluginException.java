package com.example.paypal_plugin.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Greška koja se mapira na HTTP status; poruka ide pozivaocu. */
public class PayPalPluginException extends ResponseStatusException {

    public PayPalPluginException(HttpStatus status, String message) {
        super(status, message);
    }
}
