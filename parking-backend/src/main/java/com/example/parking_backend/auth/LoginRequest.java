package com.example.parking_backend.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Telo POST /api/auth/login. */
public record LoginRequest(
        @NotBlank(message = "Obavezno polje") @Size(max = 254) String email,
        @NotBlank(message = "Obavezno polje") @Size(max = 72) String password) {
}
