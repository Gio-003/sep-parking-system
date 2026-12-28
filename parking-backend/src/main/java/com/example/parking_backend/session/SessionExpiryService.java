package com.example.parking_backend.session;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Aktivne sesije kojima je prošao {@code endAt}: ako produženje još čeka plaćanje, sesija ide u
 * GRACE, inače u EXPIRED. GRACE bez PENDING produženja prelazi u EXPIRED. Svaka sesija u svojoj
 * DB transakciji, atomskim UPDATE-om sa uslovom na status i kraj.
 */
@Slf4j
@Service
public class SessionExpiryService {

    private static final int BATCH_SIZE = 200;

    private final ParkingSessionRepository sessions;
    private final SessionExtensionRepository extensions;
    private final SessionStatusHistoryRepository history;
    private final ExpiryNoticeService notices;
    private final TransactionTemplate tx;
    private final Clock clock;

    public SessionExpiryService(ParkingSessionRepository sessions, SessionExtensionRepository extensions,
                                SessionStatusHistoryRepository history, ExpiryNoticeService notices,
                                PlatformTransactionManager txManager, Clock clock) {
        this.sessions = sessions;
        this.extensions = extensions;
        this.history = history;
        this.notices = notices;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
    }

    public int expireDue() {
        Instant now = clock.instant();
        int changed = 0;
        List<Long> due = sessions.findDueForExpiry(now, PageRequest.of(0, BATCH_SIZE));
        for (Long id : due) {
            Boolean done = tx.execute(status -> closeActive(id, now));
            if (Boolean.TRUE.equals(done)) {
                changed++;
            }
        }
        List<Long> grace = sessions.findGrace(PageRequest.of(0, BATCH_SIZE));
        for (Long id : grace) {
            Boolean done = tx.execute(status -> closeIdleGrace(id, now));
            if (Boolean.TRUE.equals(done)) {
                changed++;
            }
        }
        return changed;
    }

    private boolean closeActive(Long id, Instant now) {
        boolean pending = extensions.existsBySessionIdAndStatus(id, ExtensionStatus.PENDING);
        if (pending) {
            if (sessions.enterGrace(id, now) != 1) {
                return false;
            }
            ParkingSession session = sessions.getReferenceById(id);
            SessionExtension extension = extensions.findBySessionIdAndStatus(id, ExtensionStatus.PENDING).orElse(null);
            history.save(SessionStatusHistory.builder()
                    .session(session)
                    .extension(extension)
                    .fromStatus(SessionStatus.ACTIVE)
                    .toStatus(SessionStatus.GRACE)
                    .endAt(session.getEndAt())
                    .reason("Isteklo vreme, produženje čeka plaćanje")
                    .occurredAt(now)
                    .build());
            notices.cancelPending(id);
            log.info("Sesija {} je u GRACE: produženje čeka ishod", id);
            return true;
        }
        if (sessions.expire(id, now) != 1) {
            return false;
        }
        ParkingSession session = sessions.getReferenceById(id);
        history.save(SessionStatusHistory.builder()
                .session(session)
                .fromStatus(SessionStatus.ACTIVE)
                .toStatus(SessionStatus.EXPIRED)
                .endAt(session.getEndAt())
                .reason("Isteklo vreme parkiranja")
                .occurredAt(now)
                .build());
        notices.cancelPending(id);
        log.info("Sesija {} je istekla", id);
        return true;
    }

    private boolean closeIdleGrace(Long id, Instant now) {
        if (extensions.existsBySessionIdAndStatus(id, ExtensionStatus.PENDING)) {
            return false;
        }
        if (sessions.expireGrace(id) != 1) {
            return false;
        }
        ParkingSession session = sessions.getReferenceById(id);
        history.save(SessionStatusHistory.builder()
                .session(session)
                .fromStatus(SessionStatus.GRACE)
                .toStatus(SessionStatus.EXPIRED)
                .endAt(session.getEndAt())
                .reason("Produženje nije uspelo ili je istekao rok")
                .occurredAt(now)
                .build());
        notices.cancelPending(id);
        log.info("Sesija {} iz GRACE prelazi u EXPIRED", id);
        return true;
    }
}
