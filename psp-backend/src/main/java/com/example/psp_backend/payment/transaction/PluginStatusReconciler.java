package com.example.psp_backend.payment.transaction;

import com.example.psp_backend.payment.plugin.PluginClient;
import com.example.psp_backend.payment.plugin.PluginPaymentStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Rezerva kad Core ne dobije (b) od plugina: transakcije u REDIRECTED duže od
 * {@code psp.transactions.redirected-check-after} (20 min; forma banke važi 15 min, a plugin
 * sam proverava banku 2 min posle isteka forme) Core proverava upitom
 * {@code GET {pluginUrl}/api/payments/{id}} i završni status primenjuje kao da ga je plugin javio.
 * <p>
 * Svaka transakcija se proverava najviše jednom po {@code redirected-recheck-every}, pa
 * plaćanja za koja plugin nema ishod ne zagušuju red. Bezbedno sa više instanci: status se
 * primenjuje pod zaključanim redom.
 */
@Component
public class PluginStatusReconciler {

    private static final Logger log = LoggerFactory.getLogger(PluginStatusReconciler.class);
    static final int BATCH = 50;

    private final PspTransactionRepository transactions;
    private final TransactionTransitions transitions;
    private final PluginClient plugins;
    private final RefundService refunds;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final Duration checkAfter;
    private final Duration recheckEvery;

    public PluginStatusReconciler(PspTransactionRepository transactions, TransactionTransitions transitions,
                                  PluginClient plugins, RefundService refunds, TransactionTemplate tx, Clock clock,
                                  @Value("${psp.transactions.redirected-check-after:20m}") Duration checkAfter,
                                  @Value("${psp.transactions.redirected-recheck-every:5m}") Duration recheckEvery) {
        this.transactions = transactions;
        this.transitions = transitions;
        this.plugins = plugins;
        this.refunds = refunds;
        this.tx = tx;
        this.clock = clock;
        this.checkAfter = checkAfter;
        this.recheckEvery = recheckEvery;
    }

    @Scheduled(fixedDelayString = "${psp.transactions.reconcile-interval-ms:60000}",
            initialDelayString = "${psp.transactions.reconcile-interval-ms:60000}")
    public void run() {
        Instant now = Instant.now(clock);
        List<Long> ids = transactions.findRedirectedToCheck(now.minus(checkAfter), now.minus(recheckEvery),
                PageRequest.of(0, BATCH));
        for (Long id : ids) {
            try {
                check(id, now);
            } catch (RuntimeException e) {
                log.error("Provera statusa kod plugina nije uspela za transakciju id={}", id, e);
            }
        }
        List<Long> refunds = transactions.findRefundPendingToCheck(now.minus(recheckEvery), PageRequest.of(0, BATCH));
        for (Long id : refunds) {
            try {
                checkRefund(id, now);
            } catch (RuntimeException e) {
                log.error("Provera refundacije kod plugina nije uspela za transakciju id={}", id, e);
            }
        }
    }

    private void check(Long id, Instant now) {
        tx.executeWithoutResult(s -> transactions.markPluginChecked(id, now));
        PspTransaction t = transactions.findById(id).orElse(null);
        if (t == null || t.getStatus() != TransactionStatus.REDIRECTED || t.getPaymentMethod() == null) {
            return;
        }
        Optional<PluginPaymentStatus> reply = plugins.status(t.getPaymentMethod(), t.getPspTransactionId());
        Optional<TransactionStatus> status = reply.flatMap(r -> finalStatus(r.status()));
        if (status.isEmpty()) {
            log.info("Plugin {} još nema ishod za transakciju {}", t.getPaymentMethod(), t.getPspTransactionId());
            return;
        }
        PluginPaymentStatus r = reply.get();
        TransactionTransitions.Outcome outcome = transitions.applyPluginStatus(t.getPspTransactionId(), t.getPaymentMethod(),
                new PluginStatusReport(status.get(), r.paymentId(), null, null, r.globalTransactionId(),
                        r.acquirerTimestamp()),
                t.getPaymentMethod() + " (upit Core-a)");
        if (outcome.result() == TransactionTransitions.Result.CONFLICT) {
            log.warn("Upit statusa za {}: {}", t.getPspTransactionId(), outcome.message());
        }
    }

    private void checkRefund(Long id, Instant now) {
        tx.executeWithoutResult(s -> transactions.markPluginChecked(id, now));
        PspTransaction t = transactions.findById(id).orElse(null);
        if (t == null || t.getStatus() != TransactionStatus.REFUND_PENDING || t.getPaymentMethod() == null) {
            return;
        }
        refunds.reconcile(t);
    }

    private static Optional<TransactionStatus> finalStatus(String pluginStatus) {
        try {
            TransactionStatus s = TransactionStatus.valueOf(pluginStatus);
            return s.isFinal() ? Optional.of(s) : Optional.empty();
        } catch (IllegalArgumentException e) {
            return Optional.empty();   // PENDING i ostali statusi plugina bez ishoda
        }
    }
}
