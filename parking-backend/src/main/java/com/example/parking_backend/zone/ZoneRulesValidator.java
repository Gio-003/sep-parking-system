package com.example.parking_backend.zone;

import java.math.BigDecimal;
import java.time.LocalTime;

/**
 * Provera konfiguracije zone pre upisa (seed): neispravna pravila bi dala pogrešnu cenu ili
 * zonu u kojoj se ništa ne može kupiti, pa aplikacija tada ne startuje.
 */
public final class ZoneRulesValidator {

    private static final int MINUTES_PER_DAY = 24 * 60;

    private ZoneRulesValidator() {
    }

    public static void validate(ParkingZone zone) {
        String code = zone.getCode();
        int min = zone.getMinDurationMinutes();
        int max = zone.getMaxDurationMinutes();
        int step = zone.getDurationStepMinutes();
        require(step > 0 && min > 0 && max >= min, code, "trajanje mora biti 0 < min <= max, korak > 0");
        require(max <= MINUTES_PER_DAY, code, "najduže trajanje je 24 h");
        require(min % step == 0 && max % step == 0, code, "min i max moraju biti deljivi korakom");
        require(!zone.getBillingDays().isEmpty(), code, "bar jedan dan naplate");
        LocalTime from = zone.getBillingStart();
        LocalTime to = zone.getBillingEnd();
        require(from.equals(to) || to.equals(LocalTime.MIDNIGHT) || from.isBefore(to), code,
                "vreme naplate ne sme da prelazi ponoć (osim do 24:00 ili ceo dan)");
        require(zone.isExtensionAllowed() || zone.getMaxExtensions() == 0, code,
                "maxExtensions mora biti 0 kad produženje nije dozvoljeno");
        require(zone.getMaxExtensions() >= 0, code, "maxExtensions >= 0");
        require(zone.getCurrency() != null && zone.getCurrency().matches("RSD|EUR|USD|CHF"), code,
                "valuta mora biti RSD, EUR, USD ili CHF (valute koje PSP prima)");

        for (PriceRule rule : zone.getPriceRules()) {
            require(rule.getPricePerHour() != null && rule.getPricePerHour().compareTo(BigDecimal.ZERO) > 0,
                    code, "cena po satu mora biti veća od 0");
        }
        // svaki minut vremena naplate pokriva tačno jedno pravilo
        for (int m = 0; m < MINUTES_PER_DAY; m++) {
            LocalTime t = LocalTime.MIDNIGHT.plusMinutes(m);
            boolean billed = from.equals(to) || (!t.isBefore(from) && (to.equals(LocalTime.MIDNIGHT) || t.isBefore(to)));
            if (!billed) {
                continue;
            }
            long covering = zone.getPriceRules().stream().filter(r -> r.covers(t)).count();
            require(covering == 1, code, "u " + t + " važi " + covering + " cenovnih pravila (mora tačno 1)");
        }
    }

    private static void require(boolean condition, String code, String message) {
        if (!condition) {
            throw new IllegalStateException("Zona " + code + ": " + message);
        }
    }
}
