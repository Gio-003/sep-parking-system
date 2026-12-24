package com.example.parking_backend.order;

import com.example.parking_backend.common.ParkingException;
import com.example.parking_backend.config.ParkingProperties;
import com.example.parking_backend.payment.PaymentOutcome;
import com.example.parking_backend.payment.PaymentOutcomeService;
import com.example.parking_backend.payment.PspClient;
import com.example.parking_backend.payment.PspInitRequest;
import com.example.parking_backend.payment.PspTransaction;
import com.example.parking_backend.pricing.PriceCalculator;
import com.example.parking_backend.pricing.Quote;
import com.example.parking_backend.session.ParkingSession;
import com.example.parking_backend.session.ParkingSessionRepository;
import com.example.parking_backend.user.AppUserRepository;
import com.example.parking_backend.vehicle.Registrations;
import com.example.parking_backend.vehicle.Vehicle;
import com.example.parking_backend.vehicle.VehicleRepository;
import com.example.parking_backend.zone.ParkingZone;
import com.example.parking_backend.zone.ParkingZoneRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;

/**
 * Kreiranje porudžbine i pokretanje plaćanja (docs/parking-psp-api.md, odeljak 1).
 * <ol>
 *   <li>U DB transakciji: provera vozila i zone, obračun cene po pravilima zone, provera da je
 *       korisnik video istu cenu, provera da vozilo nema sesiju koja traje, upis porudžbine
 *       (CREATED) sa novim {@code merchantOrderId}.</li>
 *   <li>Van DB transakcije: init kod PSP-a. Pošto je {@code merchantOrderId} već sačuvan, ponovljen
 *       init (timeout, dupli klik) daje istu transakciju.</li>
 *   <li>U DB transakciji: PENDING sa {@code pspTransactionId} i linkom za plaćanje.</li>
 * </ol>
 * Ponovljen zahtev za isto vozilo, zonu i trajanje dok porudžbina čeka plaćanje vraća istu
 * porudžbinu (zaštita od duplog klika), umesto da pravi drugu kupovinu.
 */
@Slf4j
@Service
public class OrderService {

    /** koliko dugo se nedovršena porudžbina vraća umesto nove (rok PSP-a za izbor je 15 min) */
    static final Duration REUSE_OPEN_ORDER_FOR = Duration.ofMinutes(15);
    private static final String PAYMENT_NOT_POSSIBLE = "Plaćanje trenutno nije moguće";
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    public record Created(OrderView order, boolean isNew) {
    }

    private final ParkingOrderRepository orders;
    private final ParkingZoneRepository zones;
    private final VehicleRepository vehicles;
    private final AppUserRepository users;
    private final ParkingSessionRepository sessions;
    private final PriceCalculator calculator;
    private final OrderTransitions transitions;
    private final PspClient psp;
    private final PaymentOutcomeService outcomes;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final ZoneId zoneId;

    public OrderService(ParkingOrderRepository orders, ParkingZoneRepository zones, VehicleRepository vehicles,
                        AppUserRepository users, ParkingSessionRepository sessions, PriceCalculator calculator,
                        OrderTransitions transitions, PspClient psp, PaymentOutcomeService outcomes,
                        PlatformTransactionManager txManager, Clock clock,
                        ParkingProperties properties) {
        this.orders = orders;
        this.zones = zones;
        this.vehicles = vehicles;
        this.users = users;
        this.sessions = sessions;
        this.calculator = calculator;
        this.transitions = transitions;
        this.psp = psp;
        this.outcomes = outcomes;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
        this.zoneId = properties.zoneId();
    }

    public Created create(Long userId, CreateOrderRequest request) {
        Prepared prepared = tx.execute(status -> prepare(userId, request));
        Objects.requireNonNull(prepared);
        ParkingOrder order = prepared.order();
        if (order.getStatus() == OrderStatus.PENDING) {
            return new Created(view(order.getMerchantOrderId()), false);
        }
        initAtPsp(order);
        return new Created(view(order.getMerchantOrderId()), prepared.isNew());
    }

    private record Prepared(ParkingOrder order, boolean isNew) {
    }

    private Prepared prepare(Long userId, CreateOrderRequest request) {
        Instant now = clock.instant();
        // zaključano vozilo: dva istovremena zahteva (dupli klik) ne mogu oba da naprave porudžbinu;
        // drugi čeka prvi i dobija njegovu nedovršenu porudžbinu
        Vehicle vehicle = vehicles.findForUpdate(request.vehicleId())
                .filter(v -> v.isActive() && v.getOwner().getId().equals(userId))
                .orElseThrow(() -> ParkingException.notFound("Vozilo ne postoji"));
        ParkingZone zone = zones.findWithRulesById(request.zoneId())
                .filter(ParkingZone::isActive)
                .orElseThrow(() -> ParkingException.notFound("Zona ne postoji"));

        List<ParkingOrder> open = orders.findOpen(userId, vehicle.getId(), zone.getId(), request.durationMinutes(),
                now.minus(REUSE_OPEN_ORDER_FOR), PageRequest.of(0, 1));
        if (!open.isEmpty()) {
            log.info("Ponovljen zahtev: vraća se nedovršena porudžbina {}", open.get(0).getMerchantOrderId());
            return new Prepared(open.get(0), false);
        }

        Quote quote = calculator.quote(zone, now, request.durationMinutes());
        if (quote.amount().compareTo(request.expectedAmount()) != 0) {
            throw ParkingException.conflict("Cena se u međuvremenu promenila: nova cena je "
                    + quote.amount().toPlainString() + " " + quote.currency() + ". Proverite i potvrdite ponovo.");
        }
        List<ParkingSession> running = sessions.findRunningForVehicle(vehicle.getId(), now);
        if (!running.isEmpty()) {
            ParkingSession s = running.get(0);
            throw ParkingException.conflict("Vozilo " + Registrations.display(vehicle.getRegistration())
                    + " već ima aktivnu sesiju u zoni " + s.getZone().getName() + " do "
                    + HH_MM.format(s.getEndAt().atZone(zoneId)) + ".");
        }

        ParkingOrder order = orders.save(ParkingOrder.builder()
                .merchantOrderId(MerchantOrderIds.next(now))
                .user(users.getReferenceById(userId))
                .vehicle(vehicle)
                .zone(zone)
                .type(OrderType.NEW)
                .durationMinutes(quote.durationMinutes())
                .amount(quote.amount())
                .currency(quote.currency())
                .createdAt(now)
                .updatedAt(now)
                .build());
        transitions.created(order, now);
        return new Prepared(order, true);
    }

    /** Init kod PSP-a za porudžbinu u statusu CREATED; poziva se van DB transakcije. */
    private void initAtPsp(ParkingOrder order) {
        PspInitRequest request = new PspInitRequest(order.getMerchantOrderId(), order.getAmount().setScale(2),
                order.getCurrency(), order.getCreatedAt());
        PspClient.InitOutcome outcome = psp.init(request);
        if (outcome instanceof PspClient.Initiated initiated) {
            PspTransaction t = initiated.transaction();
            String problem = checkInitResponse(order, t);
            if (problem != null) {
                log.error("PSP je za porudžbinu {} vratio neočekivan odgovor: {}", order.getMerchantOrderId(), problem);
                transitions.failIfOpen(order.getMerchantOrderId(), PAYMENT_NOT_POSSIBLE, EventSource.PSP_INIT,
                        "Neočekivan odgovor PSP-a: " + problem);
                throw new ParkingException(HttpStatus.BAD_GATEWAY, PAYMENT_NOT_POSSIBLE);
            }
            tx.executeWithoutResult(status -> markPending(order.getMerchantOrderId(), t));
            PaymentOutcome result = PaymentOutcome.from(t);
            if (result.isFinal()) {
                // ponovljen init za transakciju koja je već završena (npr. istekla): ishod kao iz upita statusa
                outcomes.apply(result, EventSource.PSP_INIT);
            }
            return;
        }
        if (outcome instanceof PspClient.Rejected rejected) {
            log.error("PSP je odbio init porudžbine {}: {}", order.getMerchantOrderId(), rejected.reason());
            transitions.failIfOpen(order.getMerchantOrderId(), PAYMENT_NOT_POSSIBLE, EventSource.PSP_INIT,
                    rejected.reason());
            throw new ParkingException(HttpStatus.BAD_GATEWAY, PAYMENT_NOT_POSSIBLE);
        }
        PspClient.Unavailable unavailable = (PspClient.Unavailable) outcome;
        log.warn("Init porudžbine {} nije uspeo: {}", order.getMerchantOrderId(), unavailable.reason());
        // porudžbina ostaje CREATED: ponovljen zahtev ili reconciler je završavaju
        throw new ParkingException(HttpStatus.SERVICE_UNAVAILABLE,
                "Servis za plaćanje trenutno nije dostupan. Pokušajte ponovo za nekoliko trenutaka.");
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
    }

    /** null ako odgovor PSP-a odgovara porudžbini, inače opis razlike */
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

    private OrderView view(String merchantOrderId) {
        return tx.execute(status -> OrderView.from(orders.findByMerchantOrderId(merchantOrderId).orElseThrow()));
    }
}
