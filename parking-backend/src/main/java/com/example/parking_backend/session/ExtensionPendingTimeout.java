package com.example.parking_backend.session;

import com.example.parking_backend.config.ExtensionProperties;
import com.example.parking_backend.order.EventSource;
import com.example.parking_backend.order.ParkingOrder;
import com.example.parking_backend.order.ParkingOrderRepository;
import com.example.parking_backend.payment.PaymentOutcome;
import com.example.parking_backend.payment.PaymentOutcomeService;
import com.example.parking_backend.payment.PspClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * PENDING starije od roka za kasnu potvrdu (20 min od {@code createdAt}) ne sme da ostane
 * zaglavljeno, ni dok je sesija još ACTIVE. Pre zatvaranja se jednom pita PSP: SUCCESS ide kroz
 * ista pravila kao webhook (posle roka → refundacija), svaki drugi ishod zatvara produženje.
 * Ako PSP nije dostupan, red ostaje PENDING za sledeći pokušaj.
 */
@Slf4j
@Service
public class ExtensionPendingTimeout {

    private final SessionExtensionRepository extensions;
    private final ParkingOrderRepository orders;
    private final PspClient psp;
    private final PaymentOutcomeService outcomes;
    private final ExtensionApplyService apply;
    private final ExtensionProperties properties;
    private final Clock clock;

    public ExtensionPendingTimeout(SessionExtensionRepository extensions, ParkingOrderRepository orders,
                                   PspClient psp, PaymentOutcomeService outcomes, ExtensionApplyService apply,
                                   ExtensionProperties properties, Clock clock) {
        this.extensions = extensions;
        this.orders = orders;
        this.psp = psp;
        this.outcomes = outcomes;
        this.apply = apply;
        this.properties = properties;
        this.clock = clock;
    }

    public int closeStale() {
        Instant cutoff = clock.instant().minus(properties.lateConfirmAfter());
        List<SessionExtension> stale = extensions.findByStatusAndCreatedAtBefore(ExtensionStatus.PENDING, cutoff);
        int closed = 0;
        for (SessionExtension extension : stale) {
            if (closeOne(extension.getMerchantOrderId())) {
                closed++;
            }
        }
        return closed;
    }

    private boolean closeOne(String merchantOrderId) {
        SessionExtension current = extensions.findByMerchantOrderId(merchantOrderId).orElse(null);
        if (current == null || current.getStatus() != ExtensionStatus.PENDING) {
            return false;
        }
        PspClient.StatusOutcome outcome = psp.status(merchantOrderId);
        if (outcome instanceof PspClient.StatusUnavailable unavailable) {
            log.warn("Rok produženja {}: PSP nije dostupan ({}); ostaje PENDING", merchantOrderId,
                    unavailable.reason());
            return false;
        }
        if (outcome instanceof PspClient.Found found) {
            PaymentOutcome payment = PaymentOutcome.from(found.transaction());
            if (payment.isFinal()) {
                outcomes.apply(payment, EventSource.PSP_STATUS);
                return extensions.findByMerchantOrderId(merchantOrderId)
                        .map(e -> e.getStatus() != ExtensionStatus.PENDING)
                        .orElse(true);
            }
        }
        apply.failIfPending(merchantOrderId, "Rok za plaćanje produženja je istekao", EventSource.SYSTEM,
                "PENDING starije od " + properties.lateConfirmAfter().toMinutes() + " min");
        ParkingOrder order = orders.findByMerchantOrderId(merchantOrderId).orElse(null);
        log.info("Produženje {} zatvoreno posle roka (status porudžbine {})", merchantOrderId,
                order == null ? "?" : order.getStatus());
        return true;
    }
}
