package com.example.qr_plugin.service;

import com.example.qr_plugin.config.ReconcilerProperties;
import com.example.qr_plugin.model.QrPayment;
import com.example.qr_plugin.model.QrPaymentStatus;
import com.example.qr_plugin.repository.QrPaymentRepository;
import com.example.qr_plugin.service.bank.BankUnavailableException;
import com.example.qr_plugin.service.core.CoreNotifier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Mehanizam kojim PSP proverava konačan status QR transakcije (spec, "Plaćanje QR kodom"): banka
 * za QR ne šalje callback, pa plugin na svakih {@code qr.reconciler.interval} pita banku
 * ({@code GET /bank/api/transactions}) za sva plaćanja koja čekaju uplatu i, kad banka ima ishod,
 * javlja ga Core-u. Isti prolaz:
 * <ol>
 *     <li>init-e bez odgovora banke starije od {@code initiated-timeout}: ako banka za njih ne zna,
 *     zahtev do nje nije stigao, pa plaćanje ide u ERROR;</li>
 *     <li>završne statuse koje Core nije potvrdio šalje ponovo (jedan pokušaj po prolazu).</li>
 * </ol>
 * KT1: jedna instanca. Za KO, sa više instanci, prolaz mora da se zaključa (ShedLock), inače
 * svaka instanca pita banku i šalje Core-u isto.
 */
@Slf4j
@Service
public class Reconciler {

    private final QrPaymentRepository repository;
    private final BankStatusSync statusSync;
    private final CoreNotifier coreNotifier;
    private final ReconcilerProperties properties;
    private final Clock clock;

    public Reconciler(QrPaymentRepository repository, BankStatusSync statusSync, CoreNotifier coreNotifier,
                      ReconcilerProperties properties, Clock clock) {
        this.repository = repository;
        this.statusSync = statusSync;
        this.coreNotifier = coreNotifier;
        this.properties = properties;
        this.clock = clock;
    }

    public record Report(int checked, int resolved, int resent) {
    }

    public Report reconcileOnce() {
        Instant now = clock.instant();
        PageRequest batch = PageRequest.of(0, properties.batchSize());

        List<QrPayment> stale = repository.findUnresolved(now.minus(properties.initiatedTimeout()), batch);
        int resolved = 0;
        for (QrPayment payment : stale) {
            if (resolve(payment)) {
                resolved++;
            }
        }

        List<QrPayment> undelivered = repository.findUndelivered(now.minus(properties.notifyGrace()), batch);
        int resent = 0;
        for (QrPayment payment : undelivered) {
            if (coreNotifier.deliver(payment.getId(), 1)) {
                resent++;
            }
        }

        if (!stale.isEmpty() || !undelivered.isEmpty()) {
            log.info("Reconciler: provereno {}, razrešeno {}, Core-u isporučeno {} od {}",
                    stale.size(), resolved, resent, undelivered.size());
        }
        return new Report(stale.size(), resolved, resent);
    }

    private boolean resolve(QrPayment payment) {
        try {
            BankStatusSync.SyncResult result = statusSync.sync(payment);
            if (result.outcome() == BankStatusSync.Outcome.BANK_UNKNOWN
                    && payment.getStatus() == QrPaymentStatus.INITIATED) {
                log.warn("Init {} (STAN {}) nikad nije stigao do banke; plaćanje ide u ERROR",
                        payment.getPspTransactionId(), payment.getStan());
                return statusSync.applyWithoutBank(payment, QrPaymentStatus.ERROR).applied();
            }
            return result.applied();
        } catch (BankUnavailableException e) {
            log.warn("Reconciler: banka nije odgovorila za {} ({})", payment.getPspTransactionId(), e.getMessage());
            return false;
        }
    }
}
