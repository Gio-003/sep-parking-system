package com.example.psp_backend.payment.transaction;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * Audit trag promena statusa transakcije (PCI DSS 10). Upisuje se u istoj DB transakciji
 * kao i sama promena, i nikad se ne menja ni briše. Ne nosi osetljive podatke.
 */
@Entity
@Table(name = "transaction_event",
        indexes = @Index(name = "ix_tx_event_transaction", columnList = "transaction_id"))
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TransactionEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "transaction_id", nullable = false, updatable = false)
    private PspTransaction transaction;

    /** null za nastanak transakcije */
    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 16, updatable = false)
    private TransactionStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 16, updatable = false)
    private TransactionStatus toStatus;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16, updatable = false)
    private EventSource source;

    /** kratko objašnjenje, npr. kod metode ili razlog; bez podataka kartice i tajni */
    @Column(length = 255, updatable = false)
    private String detail;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;
}
