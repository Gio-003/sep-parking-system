package com.example.qr_plugin.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Greška koja se mapira na HTTP status; poruka ide pozivaocu. */
public class QrPluginException extends ResponseStatusException {

    public QrPluginException(HttpStatus status, String message) {
        super(status, message);
    }
}
