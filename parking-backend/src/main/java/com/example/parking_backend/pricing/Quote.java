package com.example.parking_backend.pricing;

import java.math.BigDecimal;
import java.time.Instant;

/** Obračunata cena za trajanje koje počinje u {@code startAt}. */
public record Quote(int durationMinutes, Instant startAt, Instant endAt, BigDecimal amount, String currency) {
}
