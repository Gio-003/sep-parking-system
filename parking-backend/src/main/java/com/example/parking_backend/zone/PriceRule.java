package com.example.parking_backend.zone;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalTime;

/**
 * Cena po satu u delu dana [{@code fromTime}, {@code toTime}) po lokalnom vremenu zone.
 * {@code fromTime > toTime} je interval preko ponoći (npr. 19:00–07:00), a
 * {@code fromTime == toTime} ceo dan. Pravila jedne zone se ne preklapaju i pokrivaju celo
 * vreme naplate (proverava {@code ZoneRulesValidator}).
 */
@Entity
@Table(name = "price_rule")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PriceRule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "zone_id", nullable = false)
    private ParkingZone zone;

    @Column(name = "from_time", nullable = false)
    private LocalTime fromTime;

    @Column(name = "to_time", nullable = false)
    private LocalTime toTime;

    @Column(name = "price_per_hour", nullable = false, precision = 19, scale = 4)
    private BigDecimal pricePerHour;

    /** da li minut koji počinje u {@code time} pripada ovom pravilu */
    public boolean covers(LocalTime time) {
        if (fromTime.equals(toTime)) {
            return true;
        }
        if (fromTime.isBefore(toTime)) {
            return !time.isBefore(fromTime) && time.isBefore(toTime);
        }
        return !time.isBefore(fromTime) || time.isBefore(toTime);
    }
}
