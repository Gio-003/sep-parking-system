package com.example.parking_backend.zone;

import com.example.parking_backend.pricing.PriceCalculator;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalTime;
import java.util.List;

/** Zona sa cenovnikom i pravilima, za pregled zona u aplikaciji. */
public record ZoneView(
        Long id,
        String code,
        String name,
        String description,
        String currency,
        int minDurationMinutes,
        int maxDurationMinutes,
        int durationStepMinutes,
        /** npr. "pon–sub 07:00–21:00" */
        String billingHours,
        boolean extensionAllowed,
        int maxExtensions,
        List<PriceRuleView> priceRules,
        /** da li se u ovom trenutku može pokrenuti parkiranje */
        boolean billingNow) {

    public record PriceRuleView(LocalTime fromTime, LocalTime toTime, BigDecimal pricePerHour) {
    }

    public static ZoneView from(ParkingZone zone, boolean billingNow) {
        return new ZoneView(zone.getId(), zone.getCode(), zone.getName(), zone.getDescription(),
                zone.getCurrency(), zone.getMinDurationMinutes(), zone.getMaxDurationMinutes(),
                zone.getDurationStepMinutes(), PriceCalculator.billingDescription(zone),
                zone.isExtensionAllowed(), zone.getMaxExtensions(),
                zone.getPriceRules().stream()
                        .map(r -> new PriceRuleView(r.getFromTime(), r.getToTime(),
                                r.getPricePerHour().setScale(2, RoundingMode.HALF_UP)))
                        .toList(),
                billingNow);
    }
}
