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
 * Aktivne sesije kojima je prošao {@code endAt} prelaze u EXPIRED, uz upis u istoriju. Svaka
 * sesija u svojoj DB transakciji, atomskim UPDATE-om sa uslovom na status i kraj.
 */
@Slf4j
@Service
public class SessionExpiryService {

    private static final int BATCH_SIZE = 200;

    private final ParkingSessionRepository sessions;
    private final SessionStatusHistoryRepository history;
    private final TransactionTemplate tx;
    private final Clock clock;

    public SessionExpiryService(ParkingSessionRepository sessions, SessionStatusHistoryRepository history,
                                PlatformTransactionManager txManager, Clock clock) {
        this.sessions = sessions;
        this.history = history;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
    }

    public int expireDue() {
        Instant now = clock.instant();
        List<Long> due = sessions.findDueForExpiry(now, PageRequest.of(0, BATCH_SIZE));
        int expired = 0;
        for (Long id : due) {
            Boolean done = tx.execute(status -> {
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
                return true;
            });
            if (Boolean.TRUE.equals(done)) {
                expired++;
                log.info("Sesija {} je istekla", id);
            }
        }
        return expired;
    }
}
