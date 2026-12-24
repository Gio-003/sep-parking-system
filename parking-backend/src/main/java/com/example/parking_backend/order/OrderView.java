package com.example.parking_backend.order;

import com.example.parking_backend.vehicle.Registrations;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;

/**
 * Porudžbina za prikaz korisniku (rezultat plaćanja, istorija plaćanja). {@code paymentPageUrl}
 * postoji samo dok porudžbina čeka plaćanje.
 */
public record OrderView(
        String merchantOrderId,
        OrderType type,
        OrderStatus status,
        String statusReason,
        Long zoneId,
        String zoneCode,
        String zoneName,
        String registration,
        int durationMinutes,
        BigDecimal amount,
        String currency,
        String paymentPageUrl,
        String paymentMethod,
        Long sessionId,
        Instant sessionEndAt,
        Instant createdAt) {

    public static OrderView from(ParkingOrder o) {
        boolean open = !o.getStatus().isFinal();
        return new OrderView(o.getMerchantOrderId(), o.getType(), o.getStatus(),
                o.getStatusReason(), o.getZone().getId(), o.getZone().getCode(), o.getZone().getName(),
                Registrations.display(o.getVehicle().getRegistration()),
                o.getDurationMinutes(), o.getAmount().setScale(2, RoundingMode.HALF_UP), o.getCurrency(),
                open ? o.getPaymentPageUrl() : null, o.getPaymentMethod(),
                o.getSession() == null ? null : o.getSession().getId(),
                o.getSession() == null ? null : o.getSession().getEndAt(),
                o.getCreatedAt());
    }
}
