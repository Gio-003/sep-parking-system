package com.example.acquirer_bank.dto;

import java.time.Instant;
import java.util.List;

/**
 * Telo odgovora za greške. Nikad ne sadrži vrednosti koje je klijent poslao
 * (rejectedValue bi mogao biti PAN ili CVV), samo naziv polja i poruku.
 */
public record ApiError(
        Instant timestamp,
        int status,
        String error,
        String message,
        List<FieldError> fieldErrors,
        String redirectUrl) {

    public record FieldError(String field, String message) {
    }
}
