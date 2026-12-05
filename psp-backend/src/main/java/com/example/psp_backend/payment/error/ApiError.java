package com.example.psp_backend.payment.error;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;

/**
 * Telo greške za /api/v1/**, /api/internal/** i /checkout/** (isti oblik kao u acquirer-bank-u
 * i card-plugin-u). {@code fieldErrors} postoji samo kod 400.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiError(Instant timestamp, int status, String error, String message,
                       List<FieldError> fieldErrors) {

    public record FieldError(String field, String message) {
    }
}
