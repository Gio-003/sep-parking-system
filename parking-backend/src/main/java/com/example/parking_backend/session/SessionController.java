package com.example.parking_backend.session;

import com.example.parking_backend.security.AuthUser;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/** Parking sesije prijavljenog korisnika. */
@RestController
@RequestMapping("/api/sessions")
public class SessionController {

    private static final int HISTORY_LIMIT = 100;

    private final ParkingSessionRepository sessions;
    private final SessionService service;
    private final Clock clock;

    public SessionController(ParkingSessionRepository sessions, SessionService service, Clock clock) {
        this.sessions = sessions;
        this.service = service;
        this.clock = clock;
    }

    /** Sesije koje traju, sa preostalim vremenom; prva ističe prva. */
    @GetMapping("/active")
    @Transactional(readOnly = true)
    public List<SessionView> active(@AuthenticationPrincipal AuthUser user) {
        Instant now = clock.instant();
        return sessions.findByUserIdAndStatusOrderByEndAtAsc(user.id(), SessionStatus.ACTIVE).stream()
                .filter(s -> s.getEndAt().isAfter(now))
                .map(s -> SessionView.from(s, now))
                .toList();
    }

    /** Istorija parkiranja (sve sesije), najnovija prva. */
    @GetMapping
    @Transactional(readOnly = true)
    public List<SessionView> history(@AuthenticationPrincipal AuthUser user) {
        Instant now = clock.instant();
        return sessions.findByUserIdOrderByStartAtDesc(user.id(), PageRequest.of(0, HISTORY_LIMIT)).stream()
                .map(s -> SessionView.from(s, now))
                .toList();
    }

    /** Sesija sa uplatama i tragom promena. */
    @GetMapping("/{id}")
    public SessionDetailView detail(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        return service.detail(user.id(), id);
    }

    /** Provera plaćanja sesije kod PSP-a po GLOBAL_TRANSACTION_ID-u. */
    @GetMapping("/{id}/payment-check")
    public PaymentCheckView paymentCheck(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        return service.checkPayment(user.id(), id);
    }
}
