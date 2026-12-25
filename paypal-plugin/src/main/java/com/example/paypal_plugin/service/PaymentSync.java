package com.example.paypal_plugin.service;

import com.example.paypal_plugin.model.PayPalPayment;
import com.example.paypal_plugin.model.PayPalPaymentStatus;
import com.example.paypal_plugin.repository.PayPalPaymentRepository;
import com.example.paypal_plugin.service.core.CoreNotifier;
import com.example.paypal_plugin.service.paypal.PayPalClient;
import com.example.paypal_plugin.service.paypal.PayPalException;
import com.example.paypal_plugin.service.paypal.PayPalOrder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Jedini put do završnog statusa (osim otkazivanja): stanje ordera kod PayPal-a. Povratak kupca,
 * upit Core-a i reconciler samo pokreću ovu proveru. Kad PayPal ne odgovori, status ostaje isti.
 */
@Slf4j
@Service
public class PaymentSync {

    /** order važi 3 h; posle toga capture koji nije nastao više ne može da nastane */
    private static final Duration ORDER_LIFETIME = Duration.ofHours(3);

    private final PayPalPaymentRepository repository;
    private final PayPalClient paypal;
    private final CoreNotifier coreNotifier;
    private final Clock clock;

    public PaymentSync(PayPalPaymentRepository repository, PayPalClient paypal, CoreNotifier coreNotifier,
                       Clock clock) {
        this.repository = repository;
        this.paypal = paypal;
        this.coreNotifier = coreNotifier;
        this.clock = clock;
    }

    /** @param notifyNow povratak kupca: Core treba da zna pre preusmerenja */
    public PayPalPayment sync(PayPalPayment payment, boolean notifyNow) {
        if (payment.getStatus().isFinal()) {
            return payment;
        }
        boolean expired = !clock.instant().isBefore(payment.getExpiresAt());
        if (payment.getOrderId() == null) {
            // kupac nikad nije dobio adresu, pa ne može ni da plati
            if (expired) {
                finish(payment, PayPalPaymentStatus.ERROR, null, notifyNow);
            }
            return reload(payment);
        }
        try {
            PayPalOrder order = paypal.getOrder(payment.getOrderId());
            if (order.capture() != null) {
                applyCapture(payment, order.capture(), notifyNow);
            } else if ("APPROVED".equals(order.status())) {
                captureApproved(payment, expired, notifyNow);
            } else if ("VOIDED".equals(order.status())) {
                finish(payment, PayPalPaymentStatus.FAILED, null, notifyNow);
            } else if (expired) {
                giveUp(payment, notifyNow);
            }
        } catch (PayPalException e) {
            if (e.status() == 404 && expired) {
                giveUp(payment, notifyNow);
            } else {
                log.warn("Provera {}: PayPal HTTP {}", payment.getPspTransactionId(), e.status());
            }
        }
        return reload(payment);
    }

    /** Kupac je otkazao; moguće samo dok capture nije pokrenut. */
    public PayPalPayment cancel(PayPalPayment payment) {
        if (payment.getStatus() == PayPalPaymentStatus.PENDING) {
            finish(payment, PayPalPaymentStatus.FAILED, null, true);
        }
        return reload(payment);
    }

    private void captureApproved(PayPalPayment payment, boolean expired, boolean notifyNow) {
        if (payment.getStatus() == PayPalPaymentStatus.PENDING) {
            if (expired) {
                finish(payment, PayPalPaymentStatus.EXPIRED, null, notifyNow);
                return;
            }
            if (repository.claimCapture(payment.getId(), clock.instant()) == 0) {
                return;   // neko drugi ga obrađuje, ili je otkazano
            }
            payment = reload(payment);
        }
        try {
            PayPalOrder.Capture capture = paypal.capture(payment).capture();
            if (capture != null) {
                applyCapture(payment, capture, notifyNow);
            }
        } catch (PayPalException e) {
            if (e.hasIssue("INSTRUMENT_DECLINED") || e.hasIssue("TRANSACTION_REFUSED")) {
                finish(payment, PayPalPaymentStatus.FAILED, null, notifyNow);
            } else if (olderThanOrder(payment)) {
                finish(payment, PayPalPaymentStatus.ERROR, null, notifyNow);
            } else {
                // ishod nepoznat: ostaje CAPTURING, sledeća provera prvo čita order
                log.warn("Capture {}: PayPal HTTP {}", payment.getPspTransactionId(), e.status());
            }
        }
    }

    private void applyCapture(PayPalPayment payment, PayPalOrder.Capture capture, boolean notifyNow) {
        payment = reload(payment);
        if (payment.getStatus().isFinal()) {
            return;
        }
        if (capture.amount() == null || !payment.getPayCurrency().equals(capture.amount().currencyCode())
                || new BigDecimal(capture.amount().value()).compareTo(payment.getPayAmount()) != 0) {
            log.error("Capture {} ({}) se ne poklapa sa iznosom ili valutom; potrebna ručna provera",
                    capture.id(), payment.getPspTransactionId());
            return;
        }
        if ("COMPLETED".equals(capture.status())) {
            finish(payment, PayPalPaymentStatus.SUCCESS, capture, notifyNow);
        } else if ("DECLINED".equals(capture.status()) || "FAILED".equals(capture.status())) {
            finish(payment, PayPalPaymentStatus.FAILED, capture, notifyNow);
        } else if (payment.getStatus() == PayPalPaymentStatus.PENDING) {
            repository.claimCapture(payment.getId(), clock.instant());   // PENDING capture kod PayPal-a
        }
    }

    private void giveUp(PayPalPayment payment, boolean notifyNow) {
        if (payment.getStatus() == PayPalPaymentStatus.PENDING) {
            finish(payment, PayPalPaymentStatus.EXPIRED, null, notifyNow);
        } else if (olderThanOrder(payment)) {
            finish(payment, PayPalPaymentStatus.ERROR, null, notifyNow);
        }
    }

    private boolean olderThanOrder(PayPalPayment payment) {
        return clock.instant().isAfter(payment.getCreatedAt().plus(ORDER_LIFETIME));
    }

    private void finish(PayPalPayment payment, PayPalPaymentStatus status, PayPalOrder.Capture capture,
                        boolean notifyNow) {
        // očekivani status je onaj na osnovu kog je odlučeno: ako se u međuvremenu promenio
        // (npr. capture je počeo dok je stiglo otkazivanje), UPDATE ne menja ništa
        Instant capturedAt = capture == null ? null : capture.createTime();
        int updated = repository.finish(payment.getId(), payment.getStatus(), status,
                capture == null ? null : capture.id(), capturedAt, clock.instant());
        if (updated == 1) {
            log.info("Plaćanje {}: {}", payment.getPspTransactionId(), status);
            if (!notifyNow || !coreNotifier.deliver(payment.getId(), 1)) {
                coreNotifier.notifyAsync(payment.getId());
            }
        }
    }

    private PayPalPayment reload(PayPalPayment payment) {
        return repository.findById(payment.getId()).orElseThrow();
    }
}
