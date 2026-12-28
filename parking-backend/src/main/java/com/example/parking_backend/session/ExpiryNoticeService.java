package com.example.parking_backend.session;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;

/**
 * Zakazuje i pomera obaveštenja o isteku. Slanje radi {@link ExpiryNoticeDispatcher}. Jedinstveni ključ
 * {@code (sessionId, endAt)} garantuje najviše jedan red po sesiji i tom isteku.
 */
@Slf4j
@Service
public class ExpiryNoticeService {

    private final SessionExpiryNoticeRepository notices;

    public ExpiryNoticeService(SessionExpiryNoticeRepository notices) {
        this.notices = notices;
    }

    /** Nova ACTIVE sesija: jedan PENDING red za njen {@code endAt}. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void schedule(ParkingSession session, Instant now) {
        if (notices.findBySessionIdAndEndAt(session.getId(), session.getEndAt()).isPresent()) {
            return;
        }
        int minutes = session.getUser().getNotifyBeforeMinutes();
        Instant scheduledAt = session.getEndAt().minus(Duration.ofMinutes(minutes));
        notices.saveAndFlush(SessionExpiryNotice.builder()
                .session(session)
                .user(session.getUser())
                .endAt(session.getEndAt())
                .scheduledAt(scheduledAt)
                .status(NoticeStatus.PENDING)
                .createdAt(now)
                .build());
        log.info("Obaveštenje za sesiju {} zakazano za {} (kraj {})", session.getId(), scheduledAt,
                session.getEndAt());
    }

    /** GRACE ili EXPIRED: PENDING za ovu sesiju se više ne šalje. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void cancelPending(Long sessionId) {
        int cancelled = notices.cancelPending(sessionId);
        if (cancelled > 0) {
            log.info("Otkazano {} obaveštenja za sesiju {}", cancelled, sessionId);
        }
    }

    /**
     * Produženje je pomerilo {@code endAt}: stari PENDING se otkazuje, zakazuje se novi red za
     * novi kraj. SENT za prethodni kraj ostaje.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void reschedule(ParkingSession session, Instant now) {
        cancelPending(session.getId());
        schedule(session, now);
    }
}
