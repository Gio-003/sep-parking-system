package com.example.parking_backend.pricing;

import com.example.parking_backend.config.ParkingProperties;
import com.example.parking_backend.zone.ParkingZone;
import com.example.parking_backend.zone.PriceRule;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Obračun cene i provera pravila zone. Jedino mesto gde se računa iznos: isti kod daje cenu koja
 * se prikazuje korisniku i iznos porudžbine koji ide PSP-u.
 * <p>
 * Cena se računa po minutu: svaki minut sesije pripada jednom {@link PriceRule} (po lokalnom
 * vremenu zone), a iznos je zbir (cena po satu / 60), zaokružen na 2 decimale (HALF_UP) tek na
 * kraju. Sesija traje najviše 24 h, pa je to najviše 1440 koraka.
 * <p>
 * Pravila:
 * <ul>
 *   <li>trajanje je između min i max zone, deljivo korakom zone;</li>
 *   <li>svaki minut sesije je u vremenu naplate (dan i sat). Van naplate je parkiranje besplatno,
 *       pa sesija ne sme da počne pre početka ni da traje posle kraja naplate.</li>
 * </ul>
 */
@Component
public class PriceCalculator {

    private static final int MINUTES_PER_HOUR = 60;
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");
    private static final Locale SR = Locale.forLanguageTag("sr-Latn");

    private final ZoneId zoneId;

    public PriceCalculator(ParkingProperties properties) {
        this.zoneId = properties.zoneId();
    }

    /** Cena za tačno ovo trajanje, ili {@link ParkingRuleViolation} ako je suprotno pravilima. */
    public Quote quote(ParkingZone zone, Instant start, int durationMinutes) {
        checkDuration(zone, durationMinutes);
        unavailableReason(zone, start).ifPresent(reason -> {
            throw new ParkingRuleViolation(reason);
        });
        LocalDateTime localStart = LocalDateTime.ofInstant(start, zoneId);
        BigDecimal sumOfHourlyPrices = BigDecimal.ZERO;
        for (int minute = 0; minute < durationMinutes; minute++) {
            LocalDateTime t = localStart.plusMinutes(minute);
            if (!inBilling(zone, t)) {
                throw new ParkingRuleViolation("Izabrano trajanje prelazi kraj naplate u zoni ("
                        + HH_MM.format(t.toLocalTime()) + "). Izaberite kraće trajanje.");
            }
            sumOfHourlyPrices = sumOfHourlyPrices.add(ruleFor(zone, t.toLocalTime()).getPricePerHour());
        }
        BigDecimal amount = sumOfHourlyPrices.divide(BigDecimal.valueOf(MINUTES_PER_HOUR), 2, RoundingMode.HALF_UP);
        return new Quote(durationMinutes, start, start.plus(Duration.ofMinutes(durationMinutes)), amount,
                zone.getCurrency());
    }

    /**
     * Sva trajanja koja se u {@code start} mogu kupiti, sa cenama, od najkraćeg. Prazno ako zona
     * trenutno ne naplaćuje ili je ostalo manje vremena naplate od minimalnog trajanja.
     */
    public List<Quote> options(ParkingZone zone, Instant start) {
        List<Quote> options = new ArrayList<>();
        if (unavailableReason(zone, start).isPresent()) {
            return options;
        }
        for (int d = zone.getMinDurationMinutes(); d <= zone.getMaxDurationMinutes(); d += zone.getDurationStepMinutes()) {
            try {
                options.add(quote(zone, start, d));
            } catch (ParkingRuleViolation e) {
                break; // duže trajanje tim pre prelazi kraj naplate
            }
        }
        return options;
    }

    /** Zašto se u zoni sada ne može pokrenuti parkiranje, ili prazno ako može. */
    public Optional<String> unavailableReason(ParkingZone zone, Instant start) {
        if (!zone.isActive()) {
            return Optional.of("Zona trenutno nije u upotrebi.");
        }
        if (!inBilling(zone, LocalDateTime.ofInstant(start, zoneId))) {
            return Optional.of("Naplata u zoni sada ne važi (" + billingDescription(zone)
                    + "). Van tog vremena parkiranje je besplatno.");
        }
        return Optional.empty();
    }

    /** Da li minut koji počinje u {@code t} (lokalno vreme zone) podleže naplati. */
    public boolean inBilling(ParkingZone zone, LocalDateTime t) {
        if (!zone.getBillingDays().contains(t.getDayOfWeek())) {
            return false;
        }
        LocalTime from = zone.getBillingStart();
        LocalTime to = zone.getBillingEnd();
        LocalTime time = t.toLocalTime();
        if (from.equals(to)) {
            return true;
        }
        if (to.equals(LocalTime.MIDNIGHT)) {
            return !time.isBefore(from);
        }
        return !time.isBefore(from) && time.isBefore(to);
    }

    /** Npr. "pon–sub 07:00–21:00" ili "svakog dana 00–24 h". */
    public static String billingDescription(ParkingZone zone) {
        String days = describeDays(zone);
        if (zone.getBillingStart().equals(zone.getBillingEnd())) {
            return days + " 00–24 h";
        }
        String end = zone.getBillingEnd().equals(LocalTime.MIDNIGHT) ? "24:00" : HH_MM.format(zone.getBillingEnd());
        return days + " " + HH_MM.format(zone.getBillingStart()) + "–" + end;
    }

    private static String describeDays(ParkingZone zone) {
        List<DayOfWeek> days = zone.getBillingDays().stream().sorted().toList();
        if (days.size() == 7) {
            return "svakog dana";
        }
        boolean consecutive = days.size() > 1
                && days.get(days.size() - 1).getValue() - days.get(0).getValue() == days.size() - 1;
        if (consecutive) {
            return shortName(days.get(0)) + "–" + shortName(days.get(days.size() - 1));
        }
        return String.join(", ", days.stream().map(PriceCalculator::shortName).toList());
    }

    private static String shortName(DayOfWeek day) {
        return day.getDisplayName(TextStyle.SHORT, SR).replace(".", "");
    }

    private static void checkDuration(ParkingZone zone, int durationMinutes) {
        if (durationMinutes < zone.getMinDurationMinutes() || durationMinutes > zone.getMaxDurationMinutes()) {
            throw new ParkingRuleViolation("Trajanje u ovoj zoni mora biti od " + zone.getMinDurationMinutes()
                    + " do " + zone.getMaxDurationMinutes() + " min.");
        }
        if (durationMinutes % zone.getDurationStepMinutes() != 0) {
            throw new ParkingRuleViolation("Trajanje u ovoj zoni se kupuje u koracima od "
                    + zone.getDurationStepMinutes() + " min.");
        }
    }

    private static PriceRule ruleFor(ParkingZone zone, LocalTime time) {
        return zone.getPriceRules().stream()
                .filter(r -> r.covers(time))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "Zona " + zone.getCode() + " nema cenu za " + HH_MM.format(time)));
    }
}
