package com.example.parking_backend.session;

import com.example.parking_backend.order.OrderType;
import com.example.parking_backend.order.ParkingOrder;
import com.example.parking_backend.vehicle.Registrations;
import com.example.parking_backend.vehicle.Vehicle;
import com.example.parking_backend.vehicle.VehicleRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Aktivira sesiju za uspešno plaćenu porudžbinu. Poziva se samo iz obrade potvrđenog ishoda PSP-a
 * (webhook ili upit statusa), u istoj DB transakciji u kojoj porudžbina prelazi u PAID.
 * <p>
 * Pravilo: sesija počinje u trenutku potvrde plaćanja i traje plaćeno trajanje (korisnik ne gubi
 * vreme dok plaća). Vozilo može imati samo jednu sesiju koja traje: vozilo se zaključava, pa ni
 * dve istovremene uplate za isto vozilo ne prave dve sesije. Ako sesija ne može da se aktivira,
 * pozivalac porudžbinu vodi u REFUND_PENDING.
 */
@Slf4j
@Service
public class SessionActivator {

    public sealed interface Result {
    }

    public record Activated(ParkingSession session) implements Result {
    }

    public record Rejected(String reason) implements Result {
    }

    private final ParkingSessionRepository sessions;
    private final SessionStatusHistoryRepository history;
    private final VehicleRepository vehicles;
    private final ExpiryNoticeService notices;

    public SessionActivator(ParkingSessionRepository sessions, SessionStatusHistoryRepository history,
                            VehicleRepository vehicles, ExpiryNoticeService notices) {
        this.sessions = sessions;
        this.history = history;
        this.vehicles = vehicles;
        this.notices = notices;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Result activate(ParkingOrder order, Instant now) {
        if (order.getType() == OrderType.EXTENSION) {
            // produženje se primenjuje u ExtensionApplyService; ovde ne sme da nastane nova sesija
            return new Rejected("Produženje se ne aktivira kao nova sesija");
        }
        Vehicle vehicle = vehicles.findForUpdate(order.getVehicle().getId()).orElseThrow();
        List<ParkingSession> running = sessions.findRunningForVehicle(vehicle.getId(), now);
        if (!running.isEmpty()) {
            ParkingSession other = running.get(0);
            log.warn("Porudžbina {} je plaćena, ali vozilo {} već ima sesiju {} do {}", order.getMerchantOrderId(),
                    vehicle.getId(), other.getId(), other.getEndAt());
            return new Rejected("Vozilo " + Registrations.display(vehicle.getRegistration())
                    + " već ima aktivnu parking sesiju");
        }
        ParkingSession session = sessions.save(ParkingSession.builder()
                .user(order.getUser())
                .vehicle(vehicle)
                .zone(order.getZone())
                .initialOrder(order)
                .startAt(now)
                .endAt(now.plus(Duration.ofMinutes(order.getDurationMinutes())))
                .amountPaid(order.getAmount())
                .currency(order.getCurrency())
                .pspTransactionId(order.getPspTransactionId())
                .globalTransactionId(order.getGlobalTransactionId())
                .createdAt(now)
                .build());
        history.save(SessionStatusHistory.builder()
                .session(session)
                .fromStatus(null)
                .toStatus(SessionStatus.ACTIVE)
                .endAt(session.getEndAt())
                .reason("Plaćanje potvrđeno (" + order.getMerchantOrderId() + ")")
                .occurredAt(now)
                .build());
        notices.schedule(session, now);
        log.info("Sesija {} aktivirana: porudžbina {}, vozilo {}, zona {}, do {}", session.getId(),
                order.getMerchantOrderId(), vehicle.getId(), order.getZone().getCode(), session.getEndAt());
        return new Activated(session);
    }
}
