package com.example.parking_backend.order;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * Trag svih promena statusa porudžbine (ko, kada, iz kog u koji status i zašto). Upisuje se u
 * istoj DB transakciji kao promena i nikad se ne menja ni briše.
 */
@Entity
@Table(name = "order_event", indexes = @Index(name = "ix_order_event_order", columnList = "order_id"))
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class OrderEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false, updatable = false)
    private ParkingOrder order;

    /** null za nastanak porudžbine */
    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 16, updatable = false)
    private OrderStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 16, updatable = false)
    private OrderStatus toStatus;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16, updatable = false)
    private EventSource source;

    @Column(length = 255, updatable = false)
    private String detail;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;
}
