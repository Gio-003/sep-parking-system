package com.example.parking_backend.session;

import com.example.parking_backend.common.ParkingException;
import com.example.parking_backend.order.ParkingOrder;
import com.example.parking_backend.order.ParkingOrderRepository;
import com.example.parking_backend.payment.PspClient;
import com.example.parking_backend.payment.PspTransaction;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/** Detalji sesije i provera njenog plaćanja kod PSP-a. Korisnik vidi samo svoje sesije. */
@Slf4j
@Service
public class SessionService {

    private final ParkingSessionRepository sessions;
    private final ParkingOrderRepository orders;
    private final SessionStatusHistoryRepository history;
    private final PspClient psp;
    private final Clock clock;

    public SessionService(ParkingSessionRepository sessions, ParkingOrderRepository orders,
                          SessionStatusHistoryRepository history, PspClient psp, Clock clock) {
        this.sessions = sessions;
        this.orders = orders;
        this.history = history;
        this.psp = psp;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public SessionDetailView detail(Long userId, Long sessionId) {
        ParkingSession s = find(userId, sessionId);
        return SessionDetailView.of(s, orders.findBySessionIdOrderByCreatedAtAsc(s.getId()),
                history.findBySessionIdOrderByIdAsc(s.getId()), clock.instant());
    }

    /**
     * Pita PSP za transakciju kojom je sesija plaćena, po GLOBAL_TRANSACTION_ID-u (spec, tačka 6b).
     * Ništa ne menja: služi da korisnik (ili kontrola) vidi da PSP potvrđuje plaćanje.
     */
    public PaymentCheckView checkPayment(Long userId, Long sessionId) {
        // entity graph učitava i porudžbinu, pa poziv PSP-u ide van DB transakcije
        ParkingSession s = find(userId, sessionId);
        ParkingOrder paid = s.getInitialOrder();
        String gtid = s.getGlobalTransactionId();
        if (gtid == null) {
            throw ParkingException.conflict("Za ovu sesiju PSP nije dostavio GLOBAL_TRANSACTION_ID");
        }
        Instant now = clock.instant();
        PspClient.StatusOutcome outcome = psp.statusByGlobalTransactionId(gtid);
        if (outcome instanceof PspClient.Found found) {
            PspTransaction t = found.transaction();
            boolean confirmed = "SUCCESS".equals(t.status())
                    && Objects.equals(t.pspTransactionId(), s.getPspTransactionId())
                    && Objects.equals(t.merchantOrderId(), paid.getMerchantOrderId())
                    && t.amount() != null && t.amount().compareTo(paid.getAmount()) == 0
                    && Objects.equals(t.currency(), paid.getCurrency());
            if (!confirmed) {
                log.error("Provera sesije {}: PSP ne potvrđuje plaćanje ({}, {})", s.getId(), t.status(),
                        t.merchantOrderId());
            }
            return new PaymentCheckView(paid.getMerchantOrderId(), gtid, t.status(), t.amount(), t.currency(),
                    confirmed, now);
        }
        if (outcome instanceof PspClient.NotFound) {
            log.error("Provera sesije {}: PSP ne zna za transakciju {}", s.getId(), gtid);
            return new PaymentCheckView(paid.getMerchantOrderId(), gtid, null, null, null, false, now);
        }
        throw new ParkingException(HttpStatus.SERVICE_UNAVAILABLE,
                "Servis za plaćanje trenutno nije dostupan. Pokušajte ponovo.");
    }

    private ParkingSession find(Long userId, Long sessionId) {
        return sessions.findByIdAndUserId(sessionId, userId)
                .orElseThrow(() -> ParkingException.notFound("Sesija ne postoji"));
    }
}
