package com.example.psp_backend.payment.webhook;

import com.example.psp_backend.model.Client;
import com.example.psp_backend.payment.transaction.PspTransaction;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

/**
 * Outbox: jedan webhook događaj prema prodavcu (završni status transakcije). Upisuje se u istoj
 * DB transakciji kao i promena statusa, pa se događaj ne gubi ni kad PSP padne pre slanja.
 * <p>
 * {@code payload} je tačno telo koje se šalje; isto je u svakom ponovljenom slanju, kao i
 * {@code eventId}. Instanca koja šalje preuzima red sa SELECT … FOR UPDATE SKIP LOCKED i drži ga
 * do {@code lockedUntil} ({@code lockedBy} je ID instance).
 */
@Entity
@Table(name = "webhook_delivery",
        indexes = @Index(name = "ix_webhook_due", columnList = "status, next_attempt_at"))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class WebhookDelivery {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false, unique = true, updatable = false)
    private UUID eventId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "transaction_id", nullable = false, updatable = false)
    private PspTransaction transaction;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "client_id", nullable = false, updatable = false)
    private Client client;

    @Column(nullable = false, columnDefinition = "TEXT", updatable = false)
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private WebhookDeliveryStatus status;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "last_attempt_at")
    private Instant lastAttemptAt;

    /** kratak ishod poslednjeg pokušaja ("HTTP 500", "timeout", …); bez tela odgovora */
    @Column(name = "last_result", length = 100)
    private String lastResult;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "locked_by", length = 64)
    private String lockedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "delivered_at")
    private Instant deliveredAt;
}
