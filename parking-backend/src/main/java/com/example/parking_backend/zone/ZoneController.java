package com.example.parking_backend.zone;

import com.example.parking_backend.common.ParkingException;
import com.example.parking_backend.pricing.PriceCalculator;
import com.example.parking_backend.pricing.Quote;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/** Pregled zona i cena. Javno (bez prijave), kao cenovnik na sajtu parking servisa. */
@RestController
@RequestMapping("/api/zones")
public class ZoneController {

    private final ParkingZoneRepository zones;
    private final PriceCalculator calculator;
    private final Clock clock;

    public ZoneController(ParkingZoneRepository zones, PriceCalculator calculator, Clock clock) {
        this.zones = zones;
        this.calculator = calculator;
        this.clock = clock;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<ZoneView> list() {
        Instant now = clock.instant();
        return zones.findByActiveTrueOrderByCodeAsc().stream()
                .map(z -> ZoneView.from(z, billingNow(z, now)))
                .toList();
    }

    /** Trajanja koja se mogu kupiti ako se parkiranje pokrene sada, sa cenama. */
    @GetMapping("/{id}/quote")
    @Transactional(readOnly = true)
    public QuoteView quote(@PathVariable Long id) {
        ParkingZone zone = zones.findWithRulesById(id)
                .filter(ParkingZone::isActive)
                .orElseThrow(() -> ParkingException.notFound("Zona ne postoji"));
        Instant now = clock.instant();
        String reason = calculator.unavailableReason(zone, now).orElse(null);
        List<Quote> options = reason == null ? calculator.options(zone, now) : List.of();
        if (reason == null && options.isEmpty()) {
            reason = "Do kraja naplate je ostalo manje od najkraćeg trajanja ("
                    + zone.getMinDurationMinutes() + " min). Van naplate je parkiranje besplatno.";
        }
        return QuoteView.of(zone, now, options, reason);
    }

    private boolean billingNow(ParkingZone zone, Instant now) {
        return calculator.unavailableReason(zone, now).isEmpty();
    }
}
