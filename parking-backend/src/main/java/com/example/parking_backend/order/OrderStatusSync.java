package com.example.parking_backend.order;

import com.example.parking_backend.config.PaymentProperties;
import com.example.parking_backend.payment.PaymentOutcome;
import com.example.parking_backend.payment.PaymentOutcomeService;
import com.example.parking_backend.payment.PspClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Usklađivanje sa PSP-om kad webhook kasni ili ne stigne (docs/parking-psp-api.md, odeljak 4):
 * upit statusa po {@code merchantOrderId}, pa ista obrada kao za webhook. Pokreće ga stranica
 * rezultata plaćanja (kupac čeka duže od {@code status-check-after}) i reconciler, za porudžbine
 * bez ishoda. Svaka porudžbina se proverava najviše jednom po {@code status-recheck-every}.
 * <p>
 * Porudžbina koju PSP ne zna (init nije stigao do PSP-a) posle {@code abandon-after} prelazi u
 * FAILED: kupac nikad nije dobio link za plaćanje, pa nije ni mogao da plati.
 */
@Slf4j
@Service
public class OrderStatusSync {

    private static final int BATCH_SIZE = 50;

    private final ParkingOrderRepository orders;
    private final PspClient psp;
    private final PaymentOutcomeService outcomes;
    private final OrderTransitions transitions;
    private final PaymentProperties properties;
    private final Clock clock;

    public OrderStatusSync(ParkingOrderRepository orders, PspClient psp, PaymentOutcomeService outcomes,
                           OrderTransitions transitions, PaymentProperties properties, Clock clock) {
        this.orders = orders;
        this.psp = psp;
        this.outcomes = outcomes;
        this.transitions = transitions;
        this.properties = properties;
        this.clock = clock;
    }

    /** Proverava porudžbinu ako je bez ishoda dovoljno dugo i nije skoro proveravana. */
    public void checkIfDue(ParkingOrder order) {
        Instant now = clock.instant();
        boolean refund = order.getStatus() == OrderStatus.REFUND_PENDING;
        if (!refund && (order.getStatus().isFinal()
                || order.getCreatedAt().isAfter(now.minus(properties.statusCheckAfter())))) {
            return;
        }
        if (orders.claimStatusCheck(order.getId(), now, now.minus(properties.statusRecheckEvery())) != 1) {
            return;
        }
        check(order.getMerchantOrderId(), order.getCreatedAt(), now);
    }

    /** Reconciler: sve porudžbine bez ishoda kojima je došao red za proveru. */
    public int reconcile() {
        Instant now = clock.instant();
        List<String> due = orders.findNeedingStatusCheck(now.minus(properties.reconcileMaxAge()),
                now.minus(properties.statusCheckAfter()),
                now.minus(properties.statusRecheckEvery()), PageRequest.of(0, BATCH_SIZE));
        int checked = 0;
        for (String merchantOrderId : due) {
            ParkingOrder order = orders.findByMerchantOrderId(merchantOrderId).orElse(null);
            if (order == null
                    || orders.claimStatusCheck(order.getId(), now, now.minus(properties.statusRecheckEvery())) != 1) {
                continue;
            }
            check(merchantOrderId, order.getCreatedAt(), now);
            checked++;
        }
        return checked;
    }

    private void check(String merchantOrderId, Instant createdAt, Instant now) {
        PspClient.StatusOutcome outcome = psp.status(merchantOrderId);
        if (outcome instanceof PspClient.Found found) {
            PaymentOutcomeService.Result result =
                    outcomes.apply(PaymentOutcome.from(found.transaction()), EventSource.PSP_STATUS);
            if (result == PaymentOutcomeService.Result.MISMATCH) {
                log.error("Upit statusa za {}: PSP javlja podatke koji se ne poklapaju sa porudžbinom; "
                        + "porudžbina ostaje bez ishoda i traži ručnu proveru", merchantOrderId);
            } else {
                log.info("Upit statusa za {}: PSP {} -> {}", merchantOrderId, found.transaction().status(), result);
            }
        } else if (outcome instanceof PspClient.NotFound) {
            ParkingOrder current = orders.findByMerchantOrderId(merchantOrderId).orElse(null);
            if (current != null && current.getStatus() == OrderStatus.REFUND_PENDING) {
                log.error("Upit statusa za {}: PSP ne zna za porudžbinu koja čeka refundaciju", merchantOrderId);
            } else if (createdAt.isBefore(now.minus(properties.abandonAfter()))) {
                transitions.failIfOpen(merchantOrderId, "Plaćanje nije započeto", EventSource.SYSTEM,
                        "PSP ne zna za porudžbinu posle " + properties.abandonAfter().toMinutes() + " min");
            } else {
                log.info("Upit statusa za {}: PSP još ne zna za porudžbinu", merchantOrderId);
            }
        } else {
            log.warn("Upit statusa za {} nije uspeo: {}", merchantOrderId,
                    ((PspClient.StatusUnavailable) outcome).reason());
        }
    }
}
