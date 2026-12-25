package com.example.paypal_plugin.service;

import com.example.paypal_plugin.config.ReconcilerProperties;
import com.example.paypal_plugin.model.PayPalPayment;
import com.example.paypal_plugin.repository.PayPalPaymentRepository;
import com.example.paypal_plugin.service.core.CoreNotifier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Clock;

/** Kupci koji se nisu vratili sa PayPal-a, i statusi koje Core nije potvrdio. */
@Slf4j
@Service
public class Reconciler {

    private final PayPalPaymentRepository repository;
    private final PaymentSync sync;
    private final CoreNotifier coreNotifier;
    private final ReconcilerProperties properties;
    private final Clock clock;

    public Reconciler(PayPalPaymentRepository repository, PaymentSync sync, CoreNotifier coreNotifier,
                      ReconcilerProperties properties, Clock clock) {
        this.repository = repository;
        this.sync = sync;
        this.coreNotifier = coreNotifier;
        this.properties = properties;
        this.clock = clock;
    }

    public void reconcileOnce() {
        PageRequest batch = PageRequest.of(0, properties.batchSize());
        for (PayPalPayment payment : repository.findUnresolved(batch)) {
            try {
                repository.touch(payment.getId(), clock.instant());
                sync.sync(repository.findById(payment.getId()).orElseThrow(), false);
            } catch (RuntimeException e) {
                log.error("Reconciler: {} nije provereno", payment.getPspTransactionId(), e);
            }
        }
        for (PayPalPayment payment : repository.findUndelivered(
                clock.instant().minus(properties.notifyGrace()), batch)) {
            coreNotifier.deliver(payment.getId(), 1);
        }
    }
}
