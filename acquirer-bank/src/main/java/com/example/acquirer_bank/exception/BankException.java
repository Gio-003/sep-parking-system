package com.example.acquirer_bank.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Greška koja se mapira na HTTP status; poruka ide klijentu, pa ne sme sadržati podatke kartice. */
public class BankException extends ResponseStatusException {

    public BankException(HttpStatus status, String message) {
        super(status, message);
    }
}
