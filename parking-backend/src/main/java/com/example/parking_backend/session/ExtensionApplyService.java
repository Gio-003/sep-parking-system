package com.example.parking_backend.session;

import com.example.parking_backend.config.ExtensionProperties;
import com.example.parking_backend.order.EventSource;
import com.example.parking_backend.order.OrderStatus;
import com.example.parking_backend.order.OrderTransitions;
import com.example.parking_backend.order.ParkingOrder;
import com.example.parking_backend.order.ParkingOrderRepository;
import com.example.parking_backend.zone.ParkingZone;
import com.example.parking_backend.zone.ParkingZoneRepository;
import jakarta.persistence.EntityManager;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

/**
 * Primena ishoda plaćanja na produženje (pravila iz koraka c). Poziva se iz obrade webhook-a /
 * upita statusa i iz zatvaranja zaglavljenog PENDING-a.
 * <ul>
 *   <li>SUCCESS u roku kasne potvrde od {@code createdAt}, {@code newEndAt} još nije prošao, zona aktivna
 *       i {@code endAt} i dalje {@code baseEndAt}: sesija se produžava od {@code baseEndAt}</li>
 *   <li>SUCCESS inače: produženje i porudžbina idu u {@code REFUND_PENDING}</li>
 *   <li>FAILED / EXPIRED / ERROR: produženje FAILED, plaćeno vreme sesije ostaje</li>
 * </ul>
 */
@Slf4j
@Service
public class ExtensionApplyService {

    private final SessionExtensionRepository extensions;
    private final ParkingSessionRepository sessions;
    private final ParkingOrderRepository orders;
    private final ParkingZoneRepository zones;
    private final SessionStatusHistoryRepository history;
    private final OrderTransitions transitions;
    private final ExpiryNoticeService notices;
    private final ExtensionProperties properties;
    private final Clock clock;
    private final EntityManager entityManager;

    public ExtensionApplyService(SessionExtensionRepository extensions, ParkingSessionRepository sessions,
                                 ParkingOrderRepository orders, ParkingZoneRepository zones,
                                 SessionStatusHistoryRepository history, OrderTransitions transitions,
                                 ExpiryNoticeService notices, ExtensionProperties properties, Clock clock,
                                 EntityManager entityManager) {
        this.extensions = extensions;
        this.sessions = sessions;
        this.orders = orders;
        this.zones = zones;
        this.history = history;
        this.transitions = transitions;
        this.notices = notices;
        this.properties = properties;
        this.clock = clock;
        this.entityManager = entityManager;
    }

    /** SUCCESS: primeni produženje ili označi refundaciju. Porudžbina je već zaključana. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void paid(ParkingOrder order, EventSource source, Instant now) {
        SessionExtension extension = extensions.findForUpdate(order.getMerchantOrderId()).orElse(null);
        if (extension == null) {
            log.error("SUCCESS za produženje {}, a red produženja ne postoji", order.getMerchantOrderId());
            refund(order, source, now, "Produženje nije pronađeno");
            return;
        }
        if (extension.getStatus() == ExtensionStatus.APPLIED) {
            if (!order.getStatus().isFinal()) {
                order.setSession(extension.getSession());
                transitions.change(order, OrderStatus.PAID, source, "Produženje već primenjeno", now);
            }
            return;
        }
        if (extension.getStatus() != ExtensionStatus.PENDING) {
            refund(order, source, now, "Produženje je već " + extension.getStatus());
            return;
        }
        String reject = cannotApply(extension, now);
        if (reject != null) {
            decide(extension, ExtensionStatus.REFUND_PENDING, now);
            leaveGrace(extension, now, reject);
            refund(order, source, now, reject);
            return;
        }
        ParkingSession session = sessions.findById(extension.getSession().getId()).orElseThrow();
        SessionStatus from = session.getStatus();
        if (sessions.applyExtension(session.getId(), extension.getBaseEndAt(), extension.getNewEndAt(),
                extension.getAmount()) != 1) {
            decide(extension, ExtensionStatus.REFUND_PENDING, now);
            leaveGrace(extension, now, "Kraj sesije se u međuvremenu promenio");
            refund(order, source, now, "Kraj sesije se u međuvremenu promenio");
            return;
        }
        decide(extension, ExtensionStatus.APPLIED, now);
        if (extension.getStatus() != ExtensionStatus.APPLIED) {
            throw new IllegalStateException("Produženje " + extension.getMerchantOrderId()
                    + " nije više PENDING posle pomerenog kraja sesije");
        }
        entityManager.refresh(session);
        ParkingSession updated = session;
        history.save(SessionStatusHistory.builder()
                .session(updated)
                .extension(extension)
                .fromStatus(from)
                .toStatus(SessionStatus.ACTIVE)
                .endAt(updated.getEndAt())
                .reason("Produženje primenjeno (" + extension.getMerchantOrderId() + ")")
                .occurredAt(now)
                .build());
        notices.reschedule(updated, now);
        order.setSession(updated);
        transitions.change(order, OrderStatus.PAID, source,
                "Sesija " + updated.getId() + " produžena do " + updated.getEndAt(), now);
        log.info("Produženje {} primenjeno: sesija {} do {}", extension.getMerchantOrderId(),
                updated.getId(), updated.getEndAt());
    }

    /**
     * Novac je vraćen: produženje REFUND_PENDING → REFUNDED i trag u istoriji sesije sa
     * {@code extensionId}. Porudžbina je već zaključana.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void refunded(ParkingOrder order, Instant now) {
        SessionExtension extension = extensions.findForUpdate(order.getMerchantOrderId()).orElse(null);
        if (extension == null) {
            log.error("REFUNDED za produženje {}, a red produženja ne postoji", order.getMerchantOrderId());
            return;
        }
        if (extension.getStatus() == ExtensionStatus.REFUNDED) {
            return;
        }
        if (extension.getStatus() != ExtensionStatus.REFUND_PENDING) {
            log.warn("REFUNDED za produženje {} koje je {}", order.getMerchantOrderId(), extension.getStatus());
            return;
        }
        extension.setStatus(ExtensionStatus.REFUNDED);
        ParkingSession session = sessions.findById(extension.getSession().getId()).orElseThrow();
        history.save(SessionStatusHistory.builder()
                .session(session)
                .extension(extension)
                .fromStatus(session.getStatus())
                .toStatus(session.getStatus())
                .endAt(session.getEndAt())
                .reason("Refundacija završena (" + extension.getMerchantOrderId() + ")")
                .occurredAt(now)
                .build());
    }

    /** Plaćanje nije uspelo: produženje FAILED, {@code endAt} se ne dira. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void unpaid(ParkingOrder order, OrderStatus orderTarget, String reason, EventSource source, Instant now) {
        SessionExtension extension = extensions.findForUpdate(order.getMerchantOrderId()).orElse(null);
        if (extension != null && extension.getStatus() == ExtensionStatus.PENDING) {
            decide(extension, ExtensionStatus.FAILED, now);
            leaveGrace(extension, now, "Produženje nije uspelo");
        }
        if (!order.getStatus().isFinal()) {
            order.setStatusReason(reason);
            transitions.change(order, orderTarget, source, reason, now);
        }
    }

    /**
     * Zatvara PENDING posle neuspelog init-a ili isteka roka, ako ishod u međuvremenu nije stigao.
     */
    @Transactional
    public void failIfPending(String merchantOrderId, String reason, EventSource source, String detail) {
        // isti redosled kao webhook: prvo porudžbina, pa produženje
        orders.findForUpdate(merchantOrderId);
        SessionExtension extension = extensions.findForUpdate(merchantOrderId).orElse(null);
        Instant now = clock.instant();
        if (extension != null && extension.getStatus() == ExtensionStatus.PENDING) {
            decide(extension, ExtensionStatus.FAILED, now);
            leaveGrace(extension, now, "Produženje nije uspelo");
        }
        transitions.failIfOpen(merchantOrderId, reason, source, detail);
    }

    private String cannotApply(SessionExtension extension, Instant now) {
        if (now.isAfter(extension.getCreatedAt().plus(properties.lateConfirmAfter()))) {
            return "Potvrda je stigla posle roka za kasnu potvrdu";
        }
        if (!extension.getNewEndAt().isAfter(now)) {
            return "Novo vreme isteka je već prošlo";
        }
        ParkingZone zone = zones.findById(extension.getSession().getZone().getId()).orElse(null);
        if (zone == null || !zone.isActive()) {
            return "Zona više nije u upotrebi";
        }
        return null;
    }

    private void refund(ParkingOrder order, EventSource source, Instant now, String reason) {
        if (order.getStatus() == OrderStatus.REFUND_PENDING || order.getStatus() == OrderStatus.REFUNDED) {
            return;
        }
        if (order.getStatus().isFinal() && order.getStatus() != OrderStatus.PAID) {
            return;
        }
        order.setStatusReason(reason + ". Iznos će biti vraćen.");
        transitions.change(order, OrderStatus.REFUND_PENDING, source, reason, now);
    }

    /**
     * Produženje je već zaključano ({@code findForUpdate}). Status se menja na entitetu, da bulk
     * UPDATE ne ostavi persistence context sa starim PENDING koji bi flush vratio u bazu.
     */
    private void decide(SessionExtension extension, ExtensionStatus to, Instant now) {
        if (extension.getStatus() != ExtensionStatus.PENDING) {
            return;
        }
        extension.setStatus(to);
        extension.setDecidedAt(now);
    }

    /** GRACE → EXPIRED kad produženje više ne čeka uspeh; {@code endAt} ostaje {@code baseEndAt}. */
    private void leaveGrace(SessionExtension extension, Instant now, String reason) {
        Long sessionId = extension.getSession().getId();
        ParkingSession session = sessions.findById(sessionId).orElseThrow();
        if (session.getStatus() != SessionStatus.GRACE) {
            return;
        }
        if (sessions.expireGrace(sessionId) != 1) {
            return;
        }
        entityManager.refresh(session);
        ParkingSession closed = session;
        history.save(SessionStatusHistory.builder()
                .session(closed)
                .extension(extension)
                .fromStatus(SessionStatus.GRACE)
                .toStatus(SessionStatus.EXPIRED)
                .endAt(closed.getEndAt())
                .reason(reason)
                .occurredAt(now)
                .build());
        notices.cancelPending(sessionId);
    }
}
