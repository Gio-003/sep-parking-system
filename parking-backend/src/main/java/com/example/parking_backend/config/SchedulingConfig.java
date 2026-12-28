package com.example.parking_backend.config;

import com.example.parking_backend.order.OrderStatusSync;
import com.example.parking_backend.payment.RefundService;
import com.example.parking_backend.session.ExpiryNoticeDispatcher;
import com.example.parking_backend.session.ExtensionPendingTimeout;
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
    private final ExtensionPendingTimeout extensionTimeout;
    private final RefundService refunds;
    private final ExpiryNoticeDispatcher notices;

    public SchedulingConfig(SessionExpiryService expiry, OrderStatusSync statusSync,
                            ExtensionPendingTimeout extensionTimeout, RefundService refunds,
                            ExpiryNoticeDispatcher notices) {
        this.expiry = expiry;
        this.statusSync = statusSync;
        this.extensionTimeout = extensionTimeout;
        this.refunds = refunds;
        this.notices = notices;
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

    @Scheduled(fixedDelayString = "${parking.extensions.pending-check-interval-ms:30000}", initialDelay = 25_000)
    public void closeStaleExtensions() {
        try {
            extensionTimeout.closeStale();
        } catch (RuntimeException e) {
            log.error("Zatvaranje isteklih produženja nije uspelo", e);
        }
    }

    @Scheduled(fixedDelayString = "${parking.payments.reconcile-interval-ms:60000}", initialDelay = 30_000)
    public void retryRefunds() {
        try {
            refunds.retryPending();
        } catch (RuntimeException e) {
            log.error("Ponavljanje refundacija nije uspelo", e);
        }
    }

    @Scheduled(fixedDelayString = "${parking.notices.interval-ms:15000}", initialDelay = 15_000)
    public void sendExpiryNotices() {
        try {
            notices.sendDue();
        } catch (RuntimeException e) {
            log.error("Slanje obaveštenja o isteku nije uspelo", e);
        }
    }
}
