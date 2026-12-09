package com.example.parking_backend.order;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/**
 * Telo POST /api/orders: zona, vozilo i trajanje. Iznos računa server; {@code expectedAmount} je
 * cena koju je korisnik video (iz {@code GET /api/zones/{id}/quote}) i služi samo za proveru da se
 * nije promenila. Ne utiče na iznos porudžbine.
 */
public record CreateOrderRequest(
        @NotNull(message = "Obavezno polje") Long zoneId,
        @NotNull(message = "Obavezno polje") Long vehicleId,
        @NotNull(message = "Obavezno polje")
        @Min(value = 1, message = "Trajanje mora biti pozitivno")
        @Max(value = 1440, message = "Najduže trajanje je 24 h")
        Integer durationMinutes,
        @NotNull(message = "Obavezno polje")
        @DecimalMin(value = "0", inclusive = false, message = "Iznos mora biti veći od 0")
        @Digits(integer = 15, fraction = 2, message = "Iznos sme imati najviše 2 decimale")
        BigDecimal expectedAmount) {
}
