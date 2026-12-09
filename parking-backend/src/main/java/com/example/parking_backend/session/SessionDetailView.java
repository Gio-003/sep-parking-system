package com.example.parking_backend.session;

import com.example.parking_backend.order.OrderStatus;
import com.example.parking_backend.order.OrderType;
import com.example.parking_backend.order.ParkingOrder;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Sesija sa uplatama (prva i, na KO, produženja) i tragom promena: sve što parking čuva o
 * aktiviranom parkiranju i plaćanju (vozilo, zona, početak i kraj, iznos, valuta, identifikatori
 * transakcije).
 */
public record SessionDetailView(SessionView session, List<Payment> payments, List<Change> history) {

    public record Payment(
            String merchantOrderId,
            OrderType type,
            OrderStatus status,
            int durationMinutes,
            BigDecimal amount,
            String currency,
            String paymentMethod,
            UUID pspTransactionId,
            String globalTransactionId,
            Instant acquirerTimestamp,
            Instant createdAt) {

        static Payment from(ParkingOrder o) {
            return new Payment(o.getMerchantOrderId(), o.getType(), o.getStatus(), o.getDurationMinutes(),
                    o.getAmount().setScale(2, RoundingMode.HALF_UP), o.getCurrency(), o.getPaymentMethod(),
                    o.getPspTransactionId(), o.getGlobalTransactionId(), o.getAcquirerTimestamp(), o.getCreatedAt());
        }
    }

    public record Change(SessionStatus fromStatus, SessionStatus toStatus, Instant endAt, String reason,
                         Instant occurredAt) {

        static Change from(SessionStatusHistory h) {
            return new Change(h.getFromStatus(), h.getToStatus(), h.getEndAt(), h.getReason(), h.getOccurredAt());
        }
    }

    static SessionDetailView of(ParkingSession s, List<ParkingOrder> orders, List<SessionStatusHistory> history,
                                Instant now) {
        return new SessionDetailView(SessionView.from(s, now), orders.stream().map(Payment::from).toList(),
                history.stream().map(Change::from).toList());
    }
}
