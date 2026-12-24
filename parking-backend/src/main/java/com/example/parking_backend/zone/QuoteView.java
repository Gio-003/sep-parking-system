package com.example.parking_backend.zone;

import com.example.parking_backend.pricing.Quote;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Trajanja koja se sada mogu kupiti u zoni, sa cenama. Cena iz ovog odgovora se šalje nazad pri
 * kreiranju porudžbine ({@code expectedAmount}); ako se u međuvremenu promenila, porudžbina se
 * odbija sa 409, pa korisnik nikad ne plati iznos koji nije video.
 *
 * @param unavailableReason zašto se sada ne može kupiti parkiranje (tada je {@code options} prazno)
 */
public record QuoteView(
        Long zoneId,
        String currency,
        Instant calculatedAt,
        List<Option> options,
        String unavailableReason) {

    public record Option(int durationMinutes, BigDecimal amount, Instant endAt) {

        static Option from(Quote quote) {
            return new Option(quote.durationMinutes(), quote.amount(), quote.endAt());
        }
    }

    public static QuoteView of(ParkingZone zone, Instant now, List<Quote> quotes, String unavailableReason) {
        return new QuoteView(zone.getId(), zone.getCurrency(), now,
                quotes.stream().map(Option::from).toList(), unavailableReason);
    }
}
