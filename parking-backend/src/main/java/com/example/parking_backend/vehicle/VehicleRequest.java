package com.example.parking_backend.vehicle;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Telo POST /api/vehicles. Oznaka se normalizuje ("bg 123-ab" → "BG123AB"). */
public record VehicleRequest(
        @NotBlank(message = "Obavezno polje")
        @Size(max = 20, message = "Registarska oznaka je predugačka")
        String registration,

        @Size(max = 40, message = "Naziv može imati najviše 40 znakova")
        String label) {
}
