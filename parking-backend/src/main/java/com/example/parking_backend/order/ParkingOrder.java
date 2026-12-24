package com.example.parking_backend.order;

import com.example.parking_backend.session.ParkingSession;
import com.example.parking_backend.user.AppUser;
import com.example.parking_backend.vehicle.Vehicle;
import com.example.parking_backend.zone.ParkingZone;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Parking nalog: jedna kupovina parkinga i jedna transakcija u PSP-u. {@code merchantOrderId} se
 * pravi i čuva pre poziva PSP-u, pa ponovljen init daje istu transakciju (idempotencija PSP-a je
 * po prodavcu + merchantOrderId). Iznos i valuta se određuju na serveru pri kreiranju i više se ne
 * menjaju; isti iznos ide PSP-u i proverava se u webhook-u.
 * <p>
 * Status se menja samo kroz {@code OrderTransitions}, pod zaključanim redom, uz upis u
 * {@link OrderEvent}.
 */
@Entity
@Table(name = "parking_order",
        indexes = {
                @Index(name = "ix_order_user", columnList = "user_id"),
                @Index(name = "ix_order_status", columnList = "status")
        })
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ParkingOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** ID porudžbine prema PSP-u (MERCHANT_ORDER_ID), nasumičan; jedinstven */
    @Column(name = "merchant_order_id", nullable = false, unique = true, length = 64, updatable = false)
    private String merchantOrderId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private AppUser user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "vehicle_id", nullable = false, updatable = false)
    private Vehicle vehicle;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "zone_id", nullable = false, updatable = false)
    private ParkingZone zone;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16, updatable = false)
    private OrderType type;

    /** sesija koja se produžava (samo EXTENSION, KO) */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_session_id", updatable = false)
    private ParkingSession parentSession;

    @Column(name = "duration_minutes", nullable = false, updatable = false)
    private int durationMinutes;

    @Column(nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal amount;

    @Column(nullable = false, length = 3, updatable = false)
    private String currency;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private OrderStatus status = OrderStatus.CREATED;

    /** kratko objašnjenje za FAILED / REFUND_PENDING, prikazuje se korisniku */
    @Column(name = "status_reason", length = 255)
    private String statusReason;

    @Column(name = "psp_transaction_id", unique = true)
    private UUID pspTransactionId;

    @Column(name = "payment_page_url", length = 500)
    private String paymentPageUrl;

    /** rok PSP-a za izbor načina plaćanja */
    @Column(name = "psp_expires_at")
    private Instant pspExpiresAt;

    /** CARD, QR, ...; null dok PSP ne javi ishod */
    @Column(name = "payment_method", length = 16)
    private String paymentMethod;

    @Column(name = "global_transaction_id", length = 64)
    private String globalTransactionId;

    @Column(name = "acquirer_timestamp")
    private Instant acquirerTimestamp;

    /** sesija koja je aktivirana (ili produžena) ovom uplatom */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "session_id")
    private ParkingSession session;

    /** poslednji upit statusa PSP-u (usklađivanje kad webhook kasni) */
    @Column(name = "status_checked_at")
    private Instant statusCheckedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;
}
