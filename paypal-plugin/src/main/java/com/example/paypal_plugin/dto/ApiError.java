package com.example.paypal_plugin.dto;

import java.time.Instant;
import java.util.List;

/**
 * Telo odgovora za greške, isti oblik kao {@code ApiError} u ostalim servisima
 * (nadskup Springovog podrazumevanog tela greške). Nikad ne sadrži vrednosti iz zahteva.
 */
public record ApiError(
        Instant timestamp,
        int status,
        String error,
        String message,
        List<FieldError> fieldErrors) {

    public record FieldError(String field, String message) {
    }
}
