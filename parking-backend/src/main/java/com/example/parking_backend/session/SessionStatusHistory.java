package com.example.parking_backend.session;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * Trag promena sesije: nastanak (fromStatus null), istek, a na KO i produženja (promena
 * {@code endAt} bez promene statusa). Nikad se ne menja ni briše.
 */
@Entity
@Table(name = "session_status_history",
        indexes = @Index(name = "ix_session_history_session", columnList = "session_id"))
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SessionStatusHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "session_id", nullable = false, updatable = false)
    private ParkingSession session;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 16, updatable = false)
    private SessionStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 16, updatable = false)
    private SessionStatus toStatus;

    /** kraj sesije posle promene */
    @Column(name = "end_at", nullable = false, updatable = false)
    private Instant endAt;

    @Column(length = 255, updatable = false)
    private String reason;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;
}
