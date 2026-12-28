package com.example.parking_backend.session;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/**
 * Telo POST /api/sessions/{id}/extensions. Iznos računa server od starog {@code endAt};
 * {@code expectedAmount} je cena koju je korisnik video.
 */
public record CreateExtensionRequest(
        @NotNull(message = "Obavezno polje")
        @Min(value = 1, message = "Trajanje mora biti pozitivno")
        @Max(value = 1440, message = "Najduže trajanje je 24 h")
        Integer durationMinutes,
        @NotNull(message = "Obavezno polje")
        @DecimalMin(value = "0", inclusive = false, message = "Iznos mora biti veći od 0")
        @Digits(integer = 15, fraction = 2, message = "Iznos sme imati najviše 2 decimale")
        BigDecimal expectedAmount) {
}
