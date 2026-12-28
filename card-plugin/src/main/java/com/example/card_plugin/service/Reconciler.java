package com.example.card_plugin.service;

import com.example.card_plugin.config.ReconcilerProperties;
import com.example.card_plugin.model.CardPayment;
import com.example.card_plugin.model.CardPaymentStatus;
import com.example.card_plugin.repository.CardPaymentRepository;
import com.example.card_plugin.service.bank.BankUnavailableException;
import com.example.card_plugin.service.core.CoreNotifier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Pokriva slučajeve kada callback banke ili javljanje Core-u ne uspe:
 * <ol>
 *     <li>plaćanja bez ishoda kojima je prošao rok forme + {@code pending-grace}, i init-i bez
 *     odgovora banke stariji od {@code initiated-timeout}: pita banku. Ako banka ne zna za init,
 *     zahtev do nje nije stigao, pa plaćanje ide u ERROR;</li>
 *     <li>završni statusi koje Core nije potvrdio: jedan pokušaj po prolazu.</li>
 * </ol>
 * KT1: jedna instanca. Za KO, sa više instanci, prolaz mora da se zaključa (ShedLock), inače
 * svaka instanca pita banku i šalje Core-u isto.
 */
@Slf4j
@Service
public class Reconciler {

    private final CardPaymentRepository repository;
    private final BankStatusSync statusSync;
    private final RefundService refundService;
    private final CoreNotifier coreNotifier;
    private final ReconcilerProperties properties;
    private final Clock clock;

    public Reconciler(CardPaymentRepository repository, BankStatusSync statusSync, RefundService refundService,
                      CoreNotifier coreNotifier, ReconcilerProperties properties, Clock clock) {
        this.repository = repository;
        this.statusSync = statusSync;
        this.refundService = refundService;
        this.coreNotifier = coreNotifier;
        this.properties = properties;
        this.clock = clock;
    }

    public record Report(int checked, int resolved, int resent) {
    }

    public Report reconcileOnce() {
        Instant now = clock.instant();
        PageRequest batch = PageRequest.of(0, properties.batchSize());

        List<CardPayment> stale = repository.findStale(now.minus(properties.pendingGrace()),
                now.minus(properties.initiatedTimeout()), batch);
        int resolved = 0;
        for (CardPayment payment : stale) {
            if (resolve(payment)) {
                resolved++;
            }
        }

        List<CardPayment> refunds = repository.findRefundPending(batch);
        for (CardPayment payment : refunds) {
            if (refundService.retry(payment)) {
                resolved++;
            }
        }

        List<CardPayment> undelivered = repository.findUndelivered(now.minus(properties.notifyGrace()), batch);
        int resent = 0;
        for (CardPayment payment : undelivered) {
            if (coreNotifier.deliver(payment.getId(), 1)) {
                resent++;
            }
        }

        if (!stale.isEmpty() || !refunds.isEmpty() || !undelivered.isEmpty()) {
            log.info("Reconciler: provereno {}, refundacija {}, razrešeno {}, Core-u isporučeno {} od {}",
                    stale.size(), refunds.size(), resolved, resent, undelivered.size());
        }
        return new Report(stale.size() + refunds.size(), resolved, resent);
    }

    private boolean resolve(CardPayment payment) {
        try {
            BankStatusSync.SyncResult result = statusSync.sync(payment);
            if (result.outcome() == BankStatusSync.Outcome.BANK_UNKNOWN
                    && payment.getStatus() == CardPaymentStatus.INITIATED) {
                log.warn("Init {} (STAN {}) nikad nije stigao do banke; plaćanje ide u ERROR",
                        payment.getPspTransactionId(), payment.getStan());
                return statusSync.applyWithoutBank(payment, CardPaymentStatus.ERROR).applied();
            }
            if (result.outcome() == BankStatusSync.Outcome.BANK_UNKNOWN
                    || result.outcome() == BankStatusSync.Outcome.BANK_PENDING) {
                log.warn("Plaćanje {} je posle roka i dalje bez ishoda u banci ({})",
                        payment.getPspTransactionId(), result.outcome());
            }
            return result.applied();
        } catch (BankUnavailableException e) {
            log.warn("Reconciler: banka nije odgovorila za {} ({})", payment.getPspTransactionId(), e.getMessage());
            return false;
        }
    }
}
