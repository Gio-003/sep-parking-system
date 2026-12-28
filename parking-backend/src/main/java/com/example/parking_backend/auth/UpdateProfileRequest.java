package com.example.parking_backend.auth;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Telo PUT /api/profile: koliko minuta pre kraja sesije stiže obaveštenje. */
public record UpdateProfileRequest(
        @NotNull(message = "Unesite broj minuta")
        @Min(value = 1, message = "Obaveštenje mora biti bar 1 minut pre kraja")
        @Max(value = 60, message = "Obaveštenje može biti najviše 60 minuta pre kraja")
        Integer notifyBeforeMinutes) {
}
