package com.example.parking_backend.common;

import java.time.Instant;
import java.util.List;

/**
 * Telo odgovora za greške, isti oblik kao u psp-backend-u, card-plugin-u i acquirer-bank-u
 * (nadskup Springovog podrazumevanog tela greške). Nikad ne sadrži lozinke ni tokene iz zahteva.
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
