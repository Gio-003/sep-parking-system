package com.example.parking_backend.order;

import com.example.parking_backend.vehicle.Registrations;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

/**
 * Porudžbina za prikaz korisniku (rezultat plaćanja, istorija plaćanja). {@code paymentPageUrl}
 * postoji samo dok porudžbina čeka plaćanje.
 */
public record OrderView(
        String merchantOrderId,
        OrderType type,
        OrderStatus status,
        boolean finalStatus,
        String statusReason,
        Long zoneId,
        String zoneCode,
        String zoneName,
        Long vehicleId,
        String registration,
        int durationMinutes,
        BigDecimal amount,
        String currency,
        String paymentPageUrl,
        Instant pspExpiresAt,
        UUID pspTransactionId,
        String paymentMethod,
        String globalTransactionId,
        Long sessionId,
        Instant sessionEndAt,
        Instant createdAt,
        Instant updatedAt) {

    public static OrderView from(ParkingOrder o) {
        boolean open = !o.getStatus().isFinal();
        return new OrderView(o.getMerchantOrderId(), o.getType(), o.getStatus(), o.getStatus().isFinal(),
                o.getStatusReason(), o.getZone().getId(), o.getZone().getCode(), o.getZone().getName(),
                o.getVehicle().getId(), Registrations.display(o.getVehicle().getRegistration()),
                o.getDurationMinutes(), o.getAmount().setScale(2, RoundingMode.HALF_UP), o.getCurrency(),
                open ? o.getPaymentPageUrl() : null, o.getPspExpiresAt(), o.getPspTransactionId(),
                o.getPaymentMethod(), o.getGlobalTransactionId(),
                o.getSession() == null ? null : o.getSession().getId(),
                o.getSession() == null ? null : o.getSession().getEndAt(),
                o.getCreatedAt(), o.getUpdatedAt());
    }
}
