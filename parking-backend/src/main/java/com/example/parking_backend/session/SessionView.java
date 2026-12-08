package com.example.parking_backend.session;

import com.example.parking_backend.vehicle.Registrations;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Sesija za prikaz: aktivne (sa preostalim vremenom) i istorija parkiranja. Sesija kojoj je kraj
 * prošao prikazuje se kao EXPIRED i pre nego što je job za istek obeleži.
 *
 * @param remainingSeconds sekunde do isteka u trenutku odgovora ({@code serverTime}); 0 za isteklu
 * @param canExtend        da li pravila zone dozvoljavaju još jedno produženje (KO)
 */
public record SessionView(
        Long id,
        SessionStatus status,
        Long zoneId,
        String zoneCode,
        String zoneName,
        Long vehicleId,
        String registration,
        Instant startAt,
        Instant endAt,
        int extensionCount,
        boolean canExtend,
        BigDecimal amountPaid,
        String currency,
        UUID pspTransactionId,
        String globalTransactionId,
        long remainingSeconds,
        Instant serverTime) {

    public static SessionView from(ParkingSession s, Instant now) {
        boolean running = s.getStatus() == SessionStatus.ACTIVE && s.getEndAt().isAfter(now);
        long remaining = running ? Duration.between(now, s.getEndAt()).toSeconds() : 0;
        boolean canExtend = running && s.getZone().isExtensionAllowed()
                && s.getExtensionCount() < s.getZone().getMaxExtensions();
        return new SessionView(s.getId(), running ? SessionStatus.ACTIVE : SessionStatus.EXPIRED,
                s.getZone().getId(), s.getZone().getCode(), s.getZone().getName(),
                s.getVehicle().getId(), Registrations.display(s.getVehicle().getRegistration()),
                s.getStartAt(), s.getEndAt(), s.getExtensionCount(), canExtend, s.getAmountPaid().setScale(2, RoundingMode.HALF_UP), s.getCurrency(),
                s.getPspTransactionId(), s.getGlobalTransactionId(), remaining, now);
    }
}
