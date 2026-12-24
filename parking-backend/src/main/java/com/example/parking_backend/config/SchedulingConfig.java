package com.example.parking_backend.config;

import com.example.parking_backend.order.OrderStatusSync;
import com.example.parking_backend.session.SessionExpiryService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Pozadinski poslovi: istek sesija i usklađivanje porudžbina sa PSP-om. U testovima su isključeni
 * ({@code parking.jobs.enabled=false}) i zovu se ručno.
 * KT1: jedna instanca. Za više instanci (KO) obavezno ShedLock.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "parking.jobs.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {

    private final SessionExpiryService expiry;
    private final OrderStatusSync statusSync;

    public SchedulingConfig(SessionExpiryService expiry, OrderStatusSync statusSync) {
        this.expiry = expiry;
        this.statusSync = statusSync;
    }

    @Scheduled(fixedDelayString = "${parking.sessions.expiry-job-interval-ms:30000}", initialDelay = 10_000)
    public void expireSessions() {
        try {
            expiry.expireDue();
        } catch (RuntimeException e) {
            log.error("Istek sesija nije uspeo", e);
        }
    }

    @Scheduled(fixedDelayString = "${parking.payments.reconcile-interval-ms:60000}", initialDelay = 20_000)
    public void reconcileOrders() {
        try {
            statusSync.reconcile();
        } catch (RuntimeException e) {
            log.error("Usklađivanje porudžbina sa PSP-om nije uspelo", e);
        }
    }
}
