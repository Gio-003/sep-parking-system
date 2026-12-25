package com.example.parking_backend.session;

import com.example.parking_backend.order.ParkingOrder;
import com.example.parking_backend.user.AppUser;
import com.example.parking_backend.vehicle.Vehicle;
import com.example.parking_backend.zone.ParkingZone;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Aktivirano parkiranje. Nastaje isključivo iz uspešno plaćene porudžbine (webhook PSP-a ili upit
 * statusa), nikad iz redirect-a korisnika. Čuva vozilo, zonu, početak i kraj, plaćeni iznos,
 * valutu i identifikatore transakcije (spec: "Nakon uspešnog plaćanja sistem aktivira parking
 * sesiju i čuva podatke o ...").
 * <p>
 * {@code amountPaid} je zbir svih uplata (prva + produženja, KO). {@code version} je optimističko
 * zaključavanje za produženje (KO, specijalni slučaj 6). Status {@code GRACE}: istekla, a
 * produženje pokrenuto pre isteka još čeka ishod plaćanja.
 */
@Entity
@Table(name = "parking_session",
        indexes = {
                @Index(name = "ix_session_user", columnList = "user_id"),
                @Index(name = "ix_session_vehicle_status", columnList = "vehicle_id, status"),
                @Index(name = "ix_session_status_end", columnList = "status, end_at")
        })
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ParkingSession {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private AppUser user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "vehicle_id", nullable = false, updatable = false)
    private Vehicle vehicle;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "zone_id", nullable = false, updatable = false)
    private ParkingZone zone;

    /** porudžbina kojom je sesija pokrenuta */
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "initial_order_id", nullable = false, unique = true, updatable = false)
    private ParkingOrder initialOrder;

    @Column(name = "start_at", nullable = false, updatable = false)
    private Instant startAt;

    @Column(name = "end_at", nullable = false)
    private Instant endAt;

    @Builder.Default
    @Column(name = "extension_count", nullable = false)
    private int extensionCount = 0;

    @Column(name = "amount_paid", nullable = false, precision = 19, scale = 4)
    private BigDecimal amountPaid;

    @Column(nullable = false, length = 3, updatable = false)
    private String currency;

    /** transakcija u PSP-u kojom je sesija plaćena */
    @Column(name = "psp_transaction_id", nullable = false, updatable = false)
    private UUID pspTransactionId;

    @Column(name = "global_transaction_id", length = 64, updatable = false)
    private String globalTransactionId;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private SessionStatus status = SessionStatus.ACTIVE;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Version
    private Long version;
}
