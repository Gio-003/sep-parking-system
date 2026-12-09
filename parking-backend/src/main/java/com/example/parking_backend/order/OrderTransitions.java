package com.example.parking_backend.order;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

/**
 * Jedino mesto gde se menja status porudžbine. Svaka promena upisuje {@link OrderEvent} u istoj
 * DB transakciji. Pozivalac drži zaključan red porudžbine ({@code findForUpdate}), pa istovremeni
 * pokušaji ne mogu oba da promene status.
 */
@Slf4j
@Service
public class OrderTransitions {

    private final OrderEventRepository events;
    private final ParkingOrderRepository orders;
    private final Clock clock;

    public OrderTransitions(OrderEventRepository events, ParkingOrderRepository orders, Clock clock) {
        this.events = events;
        this.orders = orders;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void created(ParkingOrder order, Instant now) {
        record(order, null, OrderStatus.CREATED, EventSource.USER,
                order.getZone().getCode() + ", " + order.getDurationMinutes() + " min, "
                        + order.getAmount().toPlainString() + " " + order.getCurrency(), now);
    }

    /**
     * Menja status zaključane porudžbine i beleži promenu. Završni status se ne menja, osim
     * PAID/REFUND_PENDING → REFUNDED (refundacija, KO).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void change(ParkingOrder order, OrderStatus to, EventSource source, String detail, Instant now) {
        OrderStatus from = order.getStatus();
        if (from == to) {
            return;
        }
        boolean refund = to == OrderStatus.REFUNDED
                && (from == OrderStatus.PAID || from == OrderStatus.REFUND_PENDING);
        if (from.isFinal() && !refund) {
            throw new IllegalStateException("Porudžbina " + order.getMerchantOrderId() + " je već " + from);
        }
        order.setStatus(to);
        order.setUpdatedAt(now);
        record(order, from, to, source, detail, now);
        log.info("Porudžbina {}: {} -> {} ({}{})", order.getMerchantOrderId(), from, to, source,
                detail == null ? "" : ", " + detail);
    }

    /**
     * Porudžbina bez ishoda prelazi u FAILED (PSP odbio init, PSP ne zna za porudžbinu). Ako je
     * ishod u međuvremenu stigao, ništa se ne menja.
     *
     * @param reason poruka za korisnika
     * @param detail razlog za trag promena
     */
    @Transactional
    public void failIfOpen(String merchantOrderId, String reason, EventSource source, String detail) {
        ParkingOrder order = orders.findForUpdate(merchantOrderId).orElseThrow();
        if (!order.getStatus().isFinal()) {
            order.setStatusReason(reason);
            change(order, OrderStatus.FAILED, source, detail, clock.instant());
        }
    }

    private void record(ParkingOrder order, OrderStatus from, OrderStatus to, EventSource source, String detail,
                        Instant now) {
        events.save(OrderEvent.builder()
                .order(order)
                .fromStatus(from)
                .toStatus(to)
                .source(source)
                .detail(detail == null ? null : truncate(detail))
                .occurredAt(now)
                .build());
    }

    private static String truncate(String s) {
        return s.length() <= 255 ? s : s.substring(0, 255);
    }
}
