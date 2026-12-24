package com.example.card_plugin.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Greška koja se mapira na HTTP status; poruka ide pozivaocu. */
public class CardPluginException extends ResponseStatusException {

    public CardPluginException(HttpStatus status, String message) {
        super(status, message);
    }
}
