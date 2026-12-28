package com.example.parking_backend.session;

import com.example.parking_backend.config.ParkingProperties;
import com.example.parking_backend.vehicle.Registrations;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/**
 * Šalje dospela obaveštenja o isteku. Sa više instanci svaka ima svoj ID; preuzimanje je
 * FOR UPDATE SKIP LOCKED + zakup, a SENT se upisuje samo ako ova instanca i dalje drži red.
 */
@Slf4j
@Service
public class ExpiryNoticeDispatcher {

    private final ExpiryNoticeStore store;
    private final ExpiryNoticeMailer mailer;
    private final ParkingProperties parking;
    private final Clock clock;
    private final String frontendUrl;
    private final String instanceId = UUID.randomUUID().toString();
    private final DateTimeFormatter clockFormat;

    public ExpiryNoticeDispatcher(ExpiryNoticeStore store, ExpiryNoticeMailer mailer, ParkingProperties parking,
                                  Clock clock,
                                  @Value("${parking.frontend-url:${PARKING_FRONTEND_URL:https://localhost:4203}}")
                                  String frontendUrl) {
        this.store = store;
        this.mailer = mailer;
        this.parking = parking;
        this.clock = clock;
        this.frontendUrl = trimSlash(frontendUrl);
        this.clockFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy. HH:mm").withZone(parking.zoneId());
    }

    public String instanceId() {
        return instanceId;
    }

    public int sendDue() {
        return sendDue(instanceId);
    }

    /** Jedan prolaz: otkaži istekla, preuzmi dospela, pošalji ako sesija i dalje važi. */
    public int sendDue(String instanceId) {
        Instant now = clock.instant();
        int cancelled = store.cancelExpired(now);
        if (cancelled > 0) {
            log.info("Otkazano {} obaveštenja posle isteka", cancelled);
        }
        List<Long> claimed = store.claim(instanceId, now);
        int sent = 0;
        for (Long id : claimed) {
            if (deliver(id, instanceId)) {
                sent++;
            }
        }
        return sent;
    }

    private boolean deliver(Long id, String instanceId) {
        Instant now = clock.instant();
        SessionExpiryNotice notice = store.load(id);
        if (notice == null || notice.getStatus() != NoticeStatus.PENDING
                || !instanceId.equals(notice.getLockedBy())) {
            return false;
        }
        ParkingSession session = notice.getSession();
        if (!stillValid(session, notice, now)) {
            store.cancelOwned(id, instanceId);
            log.info("Obaveštenje {} otkazano pre slanja (sesija {}, status {}, kraj {})",
                    id, session.getId(), session.getStatus(), session.getEndAt());
            return false;
        }
        try {
            mailer.send(notice.getUser().getEmail(), subject(session), body(session, now));
        } catch (RuntimeException e) {
            store.releaseOwned(id, instanceId);
            log.warn("Obaveštenje {} nije poslato ({}), ostaje PENDING", id, e.getMessage());
            return false;
        }
        Instant after = clock.instant();
        SessionExpiryNotice latest = store.load(id);
        if (latest == null || latest.getStatus() != NoticeStatus.PENDING
                || !instanceId.equals(latest.getLockedBy())) {
            log.warn("Obaveštenje {}: zakup je izgubljen ili je red otkazan, ishod slanja se ne upisuje", id);
            return false;
        }
        if (!stillValid(latest.getSession(), latest, after)) {
            store.cancelOwned(id, instanceId);
            log.info("Obaveštenje {} nije označeno kao SENT: sesija se promenila tokom slanja", id);
            return false;
        }
        if (!store.markSent(id, instanceId, after)) {
            log.warn("Obaveštenje {}: zakup je izgubljen, ishod slanja se ne upisuje", id);
            return false;
        }
        log.info("Obaveštenje {} poslato za sesiju {}", id, session.getId());
        return true;
    }

    private static boolean stillValid(ParkingSession session, SessionExpiryNotice notice, Instant now) {
        return session.getStatus() == SessionStatus.ACTIVE
                && session.getEndAt().equals(notice.getEndAt())
                && now.isBefore(session.getEndAt());
    }

    private String subject(ParkingSession session) {
        return "Parking ističe uskoro — " + Registrations.display(session.getVehicle().getRegistration());
    }

    private String body(ParkingSession session, Instant now) {
        String vehicle = Registrations.display(session.getVehicle().getRegistration());
        String zone = session.getZone().getCode() + " " + session.getZone().getName();
        String end = clockFormat.format(session.getEndAt());
        String sessionUrl = frontendUrl + "/sesije/" + session.getId();
        StringBuilder text = new StringBuilder();
        text.append("Vozilo ").append(vehicle).append(" je parkirano u zoni ").append(zone)
                .append(" do ").append(end).append(".\n\n");
        text.append("Sesija: ").append(sessionUrl).append('\n');
        if (canExtend(session, now)) {
            text.append("Produženje: ").append(sessionUrl).append("/produzenje\n");
        }
        text.append("\nPrijavite se da biste otvorili sesiju.\n");
        return text.toString();
    }

    static boolean canExtend(ParkingSession session, Instant now) {
        return session.getStatus() == SessionStatus.ACTIVE
                && session.getEndAt().isAfter(now)
                && session.getZone().isExtensionAllowed()
                && session.getExtensionCount() < session.getZone().getMaxExtensions();
    }

    private static String trimSlash(String url) {
        if (url.endsWith("/")) {
            return url.substring(0, url.length() - 1);
        }
        return url;
    }
}
