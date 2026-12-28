package com.example.parking_backend.common;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;

/**
 * Telo odgovora za greške, isti oblik kao u psp-backend-u, card-plugin-u i acquirer-bank-u
 * (nadskup Springovog podrazumevanog tela greške). Nikad ne sadrži lozinke ni tokene iz zahteva.
 * {@code paymentPageUrl} postoji samo uz 409 kad produženje već čeka plaćanje.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiError(
        Instant timestamp,
        int status,
        String error,
        String message,
        List<FieldError> fieldErrors,
        String paymentPageUrl) {

    public ApiError(Instant timestamp, int status, String error, String message, List<FieldError> fieldErrors) {
        this(timestamp, status, error, message, fieldErrors, null);
    }

    public record FieldError(String field, String message) {
    }
}
