package com.example.parking_backend.zone;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ZoneRulesValidatorTest {

    @Test
    void zoneIzSeedaSuIspravne() {
        ZoneSeeder.defaults().forEach(z -> assertThatCode(() -> ZoneRulesValidator.validate(z)).doesNotThrowAnyException());
    }

    @Test
    void cenovnikMoraDaPokrijeVremeNaplateBezPreklapanja() {
        ParkingZone z = ZoneSeeder.defaults().get(0);
        z.addPriceRule(PriceRule.builder().fromTime(LocalTime.parse("12:00")).toTime(LocalTime.parse("13:00"))
                .pricePerHour(BigDecimal.TEN).build());

        assertThatThrownBy(() -> ZoneRulesValidator.validate(z)).hasMessageContaining("2 cenovnih pravila");
    }
}
