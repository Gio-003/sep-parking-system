package com.example.parking_backend.session;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Produženje postojeće parking sesije: nova kupovina i nova PSP transakcija, vezana za sesiju.
 * Sesija se menja tek kad produženje uspe. Iznos, valuta i {@code newEndAt} se upisuju pre
 * poziva PSP-u, pa korisnik plaća tačno ono što je video. Cena se računa od {@code baseEndAt}
 * (kraj sesije u trenutku pokretanja), i kasna potvrda se primenjuje od tog trenutka.
 * <p>
 * Najviše jedno {@code PENDING} produženje po sesiji garantuje parcijalni unique indeks
 * {@code ux_one_pending_ext} (PostgreSQL, vidi {@link PendingExtensionIndex}).
 */
@Entity
@Table(name = "session_extension",
        indexes = {
                @Index(name = "ix_extension_session", columnList = "session_id"),
                @Index(name = "ix_extension_status", columnList = "status")
        })
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SessionExtension {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "session_id", nullable = false, updatable = false)
    private ParkingSession session;

    /** ID porudžbine prema PSP-u; jedinstven, isti kao na {@code ParkingOrder} produženja */
    @Column(name = "merchant_order_id", nullable = false, unique = true, length = 64, updatable = false)
    private String merchantOrderId;

    /** null dok PSP ne potvrdi init */
    @Column(name = "psp_transaction_id", unique = true)
    private UUID pspTransactionId;

    @Column(nullable = false, updatable = false)
    private int minutes;

    @Column(nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal amount;

    @Column(nullable = false, length = 3, updatable = false)
    private String currency;

    /** {@code endAt} sesije u trenutku pokretanja; primena produženja polazi od ovog vremena */
    @Column(name = "base_end_at", nullable = false, updatable = false)
    private Instant baseEndAt;

    @Column(name = "new_end_at", nullable = false, updatable = false)
    private Instant newEndAt;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ExtensionStatus status = ExtensionStatus.PENDING;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** kad je produženje izašlo iz PENDING; null dok čeka plaćanje */
    @Column(name = "decided_at")
    private Instant decidedAt;
}
