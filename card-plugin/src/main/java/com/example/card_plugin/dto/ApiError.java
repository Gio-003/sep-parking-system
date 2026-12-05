package com.example.card_plugin.dto;

import java.time.Instant;
import java.util.List;

/**
 * Telo odgovora za greške, isti oblik kao {@code ApiError} u acquirer-bank-u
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
