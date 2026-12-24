package com.example.parking_backend.pricing;

import com.example.parking_backend.config.ParkingProperties;
import com.example.parking_backend.zone.ParkingZone;
import com.example.parking_backend.zone.ZoneSeeder;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Cena i pravila zona iz seed-a; vremena su lokalna (Europe/Belgrade), 2. 12. 2026 je sreda. */
class PriceCalculatorTest {

    private static final ZoneId BELGRADE = ZoneId.of("Europe/Belgrade");
    private final PriceCalculator calculator = new PriceCalculator(
            new ParkingProperties(BELGRADE, new ParkingProperties.Cors(List.of())));

    private static ParkingZone zone(String code) {
        return ZoneSeeder.defaults().stream().filter(z -> z.getCode().equals(code)).findFirst().orElseThrow();
    }

    private static Instant at(String localDateTime) {
        return LocalDateTime.parse(localDateTime).atZone(BELGRADE).toInstant();
    }

    @Test
    void cenaPoMinutuIDobuDana() {
        assertThat(calculator.quote(zone("Z1"), at("2026-12-02T11:00"), 60).amount()).isEqualByComparingTo("120.00");
        // zelena: 07–16 h 70 RSD/h, 16–21 h 50 RSD/h; 15:30–16:30 = 35 + 25
        assertThat(calculator.quote(zone("Z3"), at("2026-12-02T15:30"), 60).amount()).isEqualByComparingTo("60.00");
        // garaža 23–02 h, preko ponoći, noćna cena
        assertThat(calculator.quote(zone("G1"), at("2026-12-02T23:00"), 180).amount()).isEqualByComparingTo("150.00");
    }

    @Test
    void trajanjeMoraDaPostujeGraniceIKorakZone() {
        assertThatThrownBy(() -> calculator.quote(zone("Z1"), at("2026-12-02T11:00"), 90))
                .isInstanceOf(ParkingRuleViolation.class).hasMessageContaining("od 30 do 60 min");
        assertThatThrownBy(() -> calculator.quote(zone("Z2"), at("2026-12-02T11:00"), 45))
                .isInstanceOf(ParkingRuleViolation.class).hasMessageContaining("koracima od 30 min");
    }

    @Test
    void sesijaMoraBitiUVremenuNaplate() {
        // prelazi 21:00
        assertThatThrownBy(() -> calculator.quote(zone("Z1"), at("2026-12-02T20:45"), 30))
                .isInstanceOf(ParkingRuleViolation.class).hasMessageContaining("kraj naplate");
        // nedelja: crvena zona ne naplaćuje
        assertThatThrownBy(() -> calculator.quote(zone("Z1"), at("2026-12-06T11:00"), 30))
                .isInstanceOf(ParkingRuleViolation.class).hasMessageContaining("pon–sub 07:00–21:00");
    }

    @Test
    void ponudaSadrziSamoTrajanjaKojaStajuDoKrajaNaplate() {
        assertThat(calculator.options(zone("Z1"), at("2026-12-02T11:00"))).extracting(Quote::durationMinutes)
                .containsExactly(30, 60);
        assertThat(calculator.options(zone("Z1"), at("2026-12-02T20:20"))).extracting(Quote::durationMinutes)
                .containsExactly(30);
        assertThat(calculator.options(zone("Z1"), at("2026-12-02T20:40"))).isEmpty();
    }
}
