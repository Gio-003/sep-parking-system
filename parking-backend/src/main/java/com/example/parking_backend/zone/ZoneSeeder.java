package com.example.parking_backend.zone;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Početne zone (samo ako zona sa istom oznakom ne postoji). Pokrivaju različita pravila iz
 * specifikacije: kratko i dugo trajanje, korak kupovine, radno vreme naplate, cena po dobu dana,
 * zabrana produženja, ograničen broj produženja i druga valuta.
 */
@Slf4j
@Component
public class ZoneSeeder implements CommandLineRunner {

    private static final Set<DayOfWeek> MON_SAT = EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.SATURDAY);
    private static final Set<DayOfWeek> MON_FRI = EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.FRIDAY);
    private static final Set<DayOfWeek> ALL_DAYS = EnumSet.allOf(DayOfWeek.class);

    private final ParkingZoneRepository zones;

    public ZoneSeeder(ParkingZoneRepository zones) {
        this.zones = zones;
    }

    @Override
    @Transactional
    public void run(String... args) {
        for (ParkingZone zone : defaults()) {
            ZoneRulesValidator.validate(zone);
            if (!zones.existsByCode(zone.getCode())) {
                zones.save(zone);
                log.info("Seed: zona {} ({})", zone.getCode(), zone.getName());
            }
        }
    }

    public static List<ParkingZone> defaults() {
        ParkingZone red = zone("Z1", "Zona 1 (crvena)",
                "Uži centar. Najduže 1 h, bez produženja.",
                "RSD", 30, 60, 30, MON_SAT, "07:00", "21:00", false, 0);
        red.addPriceRule(rule("07:00", "21:00", "120.00"));

        ParkingZone yellow = zone("Z2", "Zona 2 (žuta)",
                "Šire gradsko jezgro. Najduže 2 h, jedno produženje.",
                "RSD", 30, 120, 30, MON_SAT, "07:00", "21:00", true, 1);
        yellow.addPriceRule(rule("07:00", "21:00", "90.00"));

        ParkingZone green = zone("Z3", "Zona 3 (zelena)",
                "Stambeni delovi grada. Radnim danima, jeftinije posle 16 h. Najduže 3 h, dva produženja.",
                "RSD", 30, 180, 30, MON_FRI, "07:00", "21:00", true, 2);
        green.addPriceRule(rule("07:00", "16:00", "70.00"));
        green.addPriceRule(rule("16:00", "21:00", "50.00"));

        ParkingZone garage = zone("G1", "Garaža Centar",
                "Javna garaža, 0–24 h. Noću (19–07 h) upola jeftinije. Do 12 h, tri produženja.",
                "RSD", 60, 720, 60, ALL_DAYS, "00:00", "00:00", true, 3);
        garage.addPriceRule(rule("07:00", "19:00", "100.00"));
        garage.addPriceRule(rule("19:00", "07:00", "50.00"));

        ParkingZone airport = zone("P2", "Aerodrom P2 (EUR)",
                "Parking kod aerodroma, 0–24 h, cena u evrima. Do 24 h, bez produženja.",
                "EUR", 60, 1440, 60, ALL_DAYS, "00:00", "00:00", false, 0);
        airport.addPriceRule(rule("00:00", "00:00", "2.50"));

        return List.of(red, yellow, green, garage, airport);
    }

    private static ParkingZone zone(String code, String name, String description, String currency,
                                    int min, int max, int step, Set<DayOfWeek> days, String from, String to,
                                    boolean extensionAllowed, int maxExtensions) {
        return ParkingZone.builder()
                .code(code).name(name).description(description).currency(currency)
                .minDurationMinutes(min).maxDurationMinutes(max).durationStepMinutes(step)
                .billingDays(EnumSet.copyOf(days))
                .billingStart(LocalTime.parse(from)).billingEnd(LocalTime.parse(to))
                .extensionAllowed(extensionAllowed).maxExtensions(maxExtensions)
                .build();
    }

    private static PriceRule rule(String from, String to, String pricePerHour) {
        return PriceRule.builder()
                .fromTime(LocalTime.parse(from)).toTime(LocalTime.parse(to))
                .pricePerHour(new BigDecimal(pricePerHour))
                .build();
    }
}
