package com.example.parking_backend.session;

import com.example.parking_backend.user.AppUser;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * Zakazano obaveštenje o isteku. Jedinstveno po sesiji i {@code endAt} za koji važi: posle
 * produženja nastaje novi red za novi kraj. {@code scheduledAt} je {@code endAt} minus
 * {@code notifyBeforeMinutes} korisnika u trenutku zakazivanja.
 */
@Entity
@Table(name = "session_expiry_notice",
        uniqueConstraints = @UniqueConstraint(name = "ux_notice_session_end", columnNames = {"session_id", "end_at"}),
        indexes = {
                @Index(name = "ix_notice_status_scheduled", columnList = "status, scheduled_at"),
                @Index(name = "ix_notice_user", columnList = "user_id")
        })
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SessionExpiryNotice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "session_id", nullable = false, updatable = false)
    private ParkingSession session;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private AppUser user;

    /** {@code endAt} sesije za koji ovo obaveštenje važi */
    @Column(name = "end_at", nullable = false, updatable = false)
    private Instant endAt;

    @Column(name = "scheduled_at", nullable = false)
    private Instant scheduledAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private NoticeStatus status = NoticeStatus.PENDING;

    /** zakup za slanje sa više instanci (f2) */
    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "locked_by", length = 64)
    private String lockedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
