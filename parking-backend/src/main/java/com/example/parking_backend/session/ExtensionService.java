package com.example.parking_backend.session;

import com.example.parking_backend.common.ExtensionInProgressException;
import com.example.parking_backend.common.ParkingException;
import com.example.parking_backend.order.EventSource;
import com.example.parking_backend.order.MerchantOrderIds;
import com.example.parking_backend.order.OrderStatus;
import com.example.parking_backend.order.OrderTransitions;
import com.example.parking_backend.order.OrderType;
import com.example.parking_backend.order.ParkingOrder;
import com.example.parking_backend.order.ParkingOrderRepository;
import com.example.parking_backend.payment.PaymentOutcome;
import com.example.parking_backend.payment.PaymentOutcomeService;
import com.example.parking_backend.payment.PspClient;
import com.example.parking_backend.payment.PspInitRequest;
import com.example.parking_backend.payment.PspTransaction;
import com.example.parking_backend.pricing.PriceCalculator;
import com.example.parking_backend.pricing.Quote;
import com.example.parking_backend.user.AppUserRepository;
import com.example.parking_backend.zone.ParkingZone;
import com.example.parking_backend.zone.ParkingZoneRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Pokretanje produženja: provere iz dizajna, cena od starog {@code endAt}, upis PENDING, pa init
 * ka PSP-u van DB transakcije. Trajni i privremeni neuspeh init-a zatvaraju produženje (FAILED),
 * da PENDING ne ostane zaglavljen i da korisnik može da pokuša ponovo.
 */
@Slf4j
@Service
public class ExtensionService {

    static final String PRICE_CHANGED = "Cena se promenila";
    private static final String PAYMENT_NOT_POSSIBLE = "Plaćanje trenutno nije moguće";
    private static final String PSP_UNAVAILABLE =
            "Servis za plaćanje trenutno nije dostupan. Pokušajte ponovo za nekoliko trenutaka.";

    private final ParkingSessionRepository sessions;
    private final SessionExtensionRepository extensions;
    private final ParkingOrderRepository orders;
    private final ParkingZoneRepository zones;
    private final AppUserRepository users;
    private final PriceCalculator calculator;
    private final OrderTransitions transitions;
    private final ExtensionApplyService apply;
    private final PspClient psp;
    private final PaymentOutcomeService outcomes;
    private final TransactionTemplate tx;
    private final Clock clock;

    public ExtensionService(ParkingSessionRepository sessions, SessionExtensionRepository extensions,
                            ParkingOrderRepository orders, ParkingZoneRepository zones, AppUserRepository users,
                            PriceCalculator calculator, OrderTransitions transitions, ExtensionApplyService apply,
                            PspClient psp, PaymentOutcomeService outcomes, PlatformTransactionManager txManager,
                            Clock clock) {
        this.sessions = sessions;
        this.extensions = extensions;
        this.orders = orders;
        this.zones = zones;
        this.users = users;
        this.calculator = calculator;
        this.transitions = transitions;
        this.apply = apply;
        this.psp = psp;
        this.outcomes = outcomes;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
    }

    public ExtensionQuoteView quote(Long userId, Long sessionId) {
        return tx.execute(status -> {
            ParkingSession session = owned(userId, sessionId);
            ParkingZone zone = zoneOf(session);
            Instant now = clock.instant();
            try {
                requireExtendable(session, zone);
            } catch (ParkingException e) {
                return new ExtensionQuoteView(session.getId(), session.getEndAt(), zone.getCurrency(), now, 0,
                        List.of(), e.getMessage());
            }
            int max = maxAllowedMinutes(session, zone);
            List<ExtensionQuoteView.Option> options = new ArrayList<>();
            for (int d = zone.getMinDurationMinutes(); d <= max; d += zone.getDurationStepMinutes()) {
                Quote q = calculator.quote(zone, session.getEndAt(), d);
                options.add(new ExtensionQuoteView.Option(d, q.amount(), q.endAt()));
            }
            String reason = options.isEmpty()
                    ? "Produženje sada nije moguće. Najduže dozvoljeno trajanje je " + max + " min."
                    : null;
            return new ExtensionQuoteView(session.getId(), session.getEndAt(), zone.getCurrency(), now, max,
                    options, reason);
        });
    }

    public ExtensionView start(Long userId, Long sessionId, CreateExtensionRequest request) {
        Prepared prepared;
        try {
            prepared = tx.execute(status -> prepare(userId, sessionId, request));
        } catch (DataIntegrityViolationException e) {
            throw inProgress(sessionId);
        }
        Objects.requireNonNull(prepared);
        initAtPsp(prepared.order(), prepared.extension());
        return view(prepared.extension().getMerchantOrderId());
    }

    private record Prepared(ParkingOrder order, SessionExtension extension) {
    }

    private Prepared prepare(Long userId, Long sessionId, CreateExtensionRequest request) {
        Instant now = clock.instant();
        ParkingSession session = sessions.findForUpdate(sessionId)
                .filter(s -> s.getUser().getId().equals(userId))
                .orElseThrow(() -> ParkingException.notFound("Sesija ne postoji"));
        ParkingZone zone = zoneOf(session);
        requireExtendable(session, zone);
        checkDuration(zone, request.durationMinutes());
        int max = maxAllowedMinutes(session, zone);
        if (request.durationMinutes() > max) {
            throw new ParkingException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Najduže dozvoljeno produženje je " + max + " min.");
        }
        Quote quote = calculator.quote(zone, session.getEndAt(), request.durationMinutes());
        if (quote.amount().compareTo(request.expectedAmount()) != 0) {
            throw ParkingException.conflict(PRICE_CHANGED);
        }
        extensions.findBySessionIdAndStatus(session.getId(), ExtensionStatus.PENDING).ifPresent(pending -> {
            throw inProgress(session.getId());
        });

        String merchantOrderId = MerchantOrderIds.next(now);
        ParkingOrder order = orders.save(ParkingOrder.builder()
                .merchantOrderId(merchantOrderId)
                .user(users.getReferenceById(userId))
                .vehicle(session.getVehicle())
                .zone(zone)
                .type(OrderType.EXTENSION)
                .parentSession(session)
                .durationMinutes(quote.durationMinutes())
                .amount(quote.amount())
                .currency(quote.currency())
                .createdAt(now)
                .updatedAt(now)
                .build());
        transitions.created(order, now);
        SessionExtension extension = extensions.saveAndFlush(SessionExtension.builder()
                .session(session)
                .merchantOrderId(merchantOrderId)
                .minutes(quote.durationMinutes())
                .amount(quote.amount())
                .currency(quote.currency())
                .baseEndAt(session.getEndAt())
                .newEndAt(quote.endAt())
                .createdAt(now)
                .build());
        return new Prepared(order, extension);
    }

    private void initAtPsp(ParkingOrder order, SessionExtension extension) {
        PspInitRequest request = new PspInitRequest(order.getMerchantOrderId(), order.getAmount().setScale(2),
                order.getCurrency(), order.getCreatedAt());
        PspClient.InitOutcome outcome = psp.init(request);
        if (outcome instanceof PspClient.Initiated initiated) {
            PspTransaction t = initiated.transaction();
            String problem = checkInitResponse(order, t);
            if (problem != null) {
                log.error("PSP je za produženje {} vratio neočekivan odgovor: {}", order.getMerchantOrderId(), problem);
                apply.failIfPending(order.getMerchantOrderId(), PAYMENT_NOT_POSSIBLE, EventSource.PSP_INIT,
                        "Neočekivan odgovor PSP-a: " + problem);
                throw new ParkingException(HttpStatus.BAD_GATEWAY, PAYMENT_NOT_POSSIBLE);
            }
            tx.executeWithoutResult(status -> markPending(order.getMerchantOrderId(), t));
            PaymentOutcome result = PaymentOutcome.from(t);
            if (result.isFinal()) {
                outcomes.apply(result, EventSource.PSP_INIT);
            }
            return;
        }
        if (outcome instanceof PspClient.Rejected rejected) {
            log.error("PSP je odbio init produženja {}: {}", order.getMerchantOrderId(), rejected.reason());
            apply.failIfPending(order.getMerchantOrderId(), PAYMENT_NOT_POSSIBLE, EventSource.PSP_INIT,
                    rejected.reason());
            throw new ParkingException(HttpStatus.BAD_GATEWAY, PAYMENT_NOT_POSSIBLE);
        }
        PspClient.Unavailable unavailable = (PspClient.Unavailable) outcome;
        log.warn("Init produženja {} nije uspeo: {}", order.getMerchantOrderId(), unavailable.reason());
        apply.failIfPending(order.getMerchantOrderId(), PSP_UNAVAILABLE, EventSource.PSP_INIT, unavailable.reason());
        throw new ParkingException(HttpStatus.SERVICE_UNAVAILABLE, PSP_UNAVAILABLE);
    }

    private void markPending(String merchantOrderId, PspTransaction t) {
        ParkingOrder order = orders.findForUpdate(merchantOrderId).orElseThrow();
        if (order.getPspTransactionId() == null) {
            order.setPspTransactionId(t.pspTransactionId());
        }
        order.setPaymentPageUrl(t.paymentPageUrl());
        order.setPspExpiresAt(t.expiresAt());
        if (order.getStatus() == OrderStatus.CREATED) {
            transitions.change(order, OrderStatus.PENDING, EventSource.PSP_INIT,
                    "PSP transakcija " + t.pspTransactionId(), clock.instant());
        }
        SessionExtension extension = extensions.findForUpdate(merchantOrderId).orElseThrow();
        if (extension.getPspTransactionId() == null) {
            extension.setPspTransactionId(t.pspTransactionId());
        }
    }

    private void requireExtendable(ParkingSession session, ParkingZone zone) {
        if (session.getStatus() != SessionStatus.ACTIVE) {
            throw ParkingException.conflict("Sesija nije aktivna");
        }
        if (!zone.isActive() || !zone.isExtensionAllowed()) {
            throw new ParkingException(HttpStatus.UNPROCESSABLE_ENTITY, "Produženje nije dozvoljeno u ovoj zoni");
        }
        if (session.getExtensionCount() >= zone.getMaxExtensions()) {
            throw new ParkingException(HttpStatus.UNPROCESSABLE_ENTITY, "Dostignut maksimalan broj produženja");
        }
    }

    private static void checkDuration(ParkingZone zone, int durationMinutes) {
        if (durationMinutes < zone.getMinDurationMinutes() || durationMinutes > zone.getMaxDurationMinutes()) {
            throw ParkingException.badRequest("Trajanje u ovoj zoni mora biti od " + zone.getMinDurationMinutes()
                    + " do " + zone.getMaxDurationMinutes() + " min.");
        }
        if (durationMinutes % zone.getDurationStepMinutes() != 0) {
            throw ParkingException.badRequest("Trajanje u ovoj zoni se kupuje u koracima od "
                    + zone.getDurationStepMinutes() + " min.");
        }
    }

    /** Najduže trajanje koje staje u ukupni maksimum sesije i u preostalo vreme naplate. */
    int maxAllowedMinutes(ParkingSession session, ParkingZone zone) {
        long elapsed = Duration.between(session.getStartAt(), session.getEndAt()).toMinutes();
        int sessionRoom = (int) Math.max(0, zone.getMaxDurationMinutes() - elapsed);
        int max = 0;
        for (int d = zone.getMinDurationMinutes();
             d <= zone.getMaxDurationMinutes() && d <= sessionRoom;
             d += zone.getDurationStepMinutes()) {
            try {
                calculator.quote(zone, session.getEndAt(), d);
                max = d;
            } catch (RuntimeException e) {
                break;
            }
        }
        return max;
    }

    private ParkingSession owned(Long userId, Long sessionId) {
        return sessions.findByIdAndUserId(sessionId, userId)
                .orElseThrow(() -> ParkingException.notFound("Sesija ne postoji"));
    }

    private ParkingZone zoneOf(ParkingSession session) {
        return zones.findWithRulesById(session.getZone().getId())
                .orElseThrow(() -> ParkingException.notFound("Zona ne postoji"));
    }

    private ExtensionInProgressException inProgress(Long sessionId) {
        String url = extensions.findBySessionIdAndStatus(sessionId, ExtensionStatus.PENDING)
                .flatMap(e -> orders.findByMerchantOrderId(e.getMerchantOrderId()))
                .map(ParkingOrder::getPaymentPageUrl)
                .orElse(null);
        return new ExtensionInProgressException(url);
    }

    private ExtensionView view(String merchantOrderId) {
        return tx.execute(status -> {
            SessionExtension extension = extensions.findByMerchantOrderId(merchantOrderId).orElseThrow();
            String url = orders.findByMerchantOrderId(merchantOrderId).map(ParkingOrder::getPaymentPageUrl).orElse(null);
            return ExtensionView.of(extension, url);
        });
    }

    private static String checkInitResponse(ParkingOrder order, PspTransaction t) {
        if (!order.getMerchantOrderId().equals(t.merchantOrderId())) {
            return "merchantOrderId se ne poklapa";
        }
        if (t.amount() == null || order.getAmount().compareTo(t.amount()) != 0
                || !order.getCurrency().equals(t.currency())) {
            return "iznos ili valuta se ne poklapaju";
        }
        if (order.getPspTransactionId() != null && !order.getPspTransactionId().equals(t.pspTransactionId())) {
            return "pspTransactionId se ne poklapa";
        }
        try {
            String scheme = URI.create(t.paymentPageUrl()).getScheme();
            if (!"http".equals(scheme) && !"https".equals(scheme)) {
                return "paymentPageUrl nije http(s)";
            }
        } catch (IllegalArgumentException e) {
            return "paymentPageUrl nije ispravan URL";
        }
        return null;
    }
}
