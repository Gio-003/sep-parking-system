package com.example.parking_backend.zone;

import jakarta.persistence.*;
import lombok.*;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Parking zona ili lokacija sa pravilima (spec: "Svaka parking zona/lokacija poseduje cenovnik,
 * maksimalno dozvoljeno trajanje parkiranja i pravila produženja").
 * <ul>
 *   <li>Trajanje mora biti između {@code minDurationMinutes} i {@code maxDurationMinutes}, u
 *       koracima od {@code durationStepMinutes} (dozvoljeni vremenski intervali).</li>
 *   <li>Naplata važi danima {@code billingDays} od {@code billingStart} do {@code billingEnd}
 *       (lokalno vreme zone). {@code billingEnd} 00:00 znači ponoć (kraj dana), a
 *       {@code billingStart == billingEnd} naplatu ceo dan. Cela sesija mora biti u vremenu
 *       naplate: van njega je parkiranje besplatno, pa se ne prodaje.</li>
 *   <li>Cena po satu zavisi od doba dana ({@link PriceRule}).</li>
 *   <li>Produženje ({@code extensionAllowed}, {@code maxExtensions}) se koristi na KO.</li>
 * </ul>
 */
@Entity
@Table(name = "parking_zone")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ParkingZone {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** kratka oznaka, npr. "Z1"; jedinstvena */
    @Column(nullable = false, unique = true, length = 16)
    private String code;

    @Column(nullable = false, length = 80)
    private String name;

    @Column(length = 300)
    private String description;

    /** ISO 4217; valuta u kojoj se naplaćuje (PSP prima RSD, EUR, USD, CHF) */
    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "min_duration_minutes", nullable = false)
    private int minDurationMinutes;

    @Column(name = "max_duration_minutes", nullable = false)
    private int maxDurationMinutes;

    @Column(name = "duration_step_minutes", nullable = false)
    private int durationStepMinutes;

    @Builder.Default
    @Convert(converter = DaysOfWeekConverter.class)
    @Column(name = "billing_days", nullable = false, length = 80)
    private Set<DayOfWeek> billingDays = EnumSet.allOf(DayOfWeek.class);

    @Column(name = "billing_start", nullable = false)
    private LocalTime billingStart;

    @Column(name = "billing_end", nullable = false)
    private LocalTime billingEnd;

    @Column(name = "extension_allowed", nullable = false)
    private boolean extensionAllowed;

    /** najveći broj produženja jedne sesije; 0 kad produženje nije dozvoljeno */
    @Column(name = "max_extensions", nullable = false)
    private int maxExtensions;

    @Builder.Default
    @Column(nullable = false)
    private boolean active = true;

    @Builder.Default
    @OneToMany(mappedBy = "zone", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("fromTime ASC")
    private List<PriceRule> priceRules = new ArrayList<>();

    public void addPriceRule(PriceRule rule) {
        rule.setZone(this);
        priceRules.add(rule);
    }
}
