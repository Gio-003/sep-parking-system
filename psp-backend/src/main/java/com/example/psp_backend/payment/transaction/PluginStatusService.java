package com.example.psp_backend.payment.transaction;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Primena završnog statusa koji javlja plugin. Red se zaključava, pa istovremena javljanja
 * (callback, povratak kupca, reconciler plugina, upit Core-a) ne mogu oba da promene status.
 * <p>
 * Plugin sme da menja samo transakciju za koju je kupac izabrao njegovu metodu. Isti završni
 * status ponovo je u redu (ništa se ne menja), drugi završni status je konflikt.
 * <p>
 * Prelaz u završni status ovde dobija i webhook prema prodavcu (outbox, korak 8).
 */
@Service
public class PluginStatusService {

    private static final Logger log = LoggerFactory.getLogger(PluginStatusService.class);

    public enum Result { APPLIED, UNCHANGED, NOT_FOUND, CONFLICT }

    public record Outcome(Result result, TransactionStatus status, String message) {
    }

    private final PspTransactionRepository transactions;
    private final TransactionEventRepository events;
    private final Clock clock;

    public PluginStatusService(PspTransactionRepository transactions, TransactionEventRepository events, Clock clock) {
        this.transactions = transactions;
        this.events = events;
        this.clock = clock;
    }

    /**
     * @param code   metoda plugina koji javlja (iz njegovog tokena)
     * @param detail kratko poreklo za audit, npr. "CARD" ili "CARD (upit Core-a)"
     */
    @Transactional
    public Outcome apply(UUID pspTransactionId, String code, PluginStatusReport report, String detail) {
        if (!report.status().isFinal()) {
            throw new IllegalArgumentException("Status mora biti završni");
        }
        PspTransaction t = transactions.findForUpdate(pspTransactionId).orElse(null);
        if (t == null) {
            return new Outcome(Result.NOT_FOUND, null, "Transakcija ne postoji");
        }
        if (!code.equals(t.getPaymentMethod())) {
            log.warn("Plugin {} je javio status za transakciju {} koja nije plaćana tom metodom", code, pspTransactionId);
            return new Outcome(Result.CONFLICT, t.getStatus(), "Transakcija se ne plaća ovim načinom plaćanja");
        }
        if (t.getPaymentId() != null && report.paymentId() != null && !t.getPaymentId().equals(report.paymentId())) {
            log.warn("Plugin {} je javio status za transakciju {} sa drugim paymentId", code, pspTransactionId);
            return new Outcome(Result.CONFLICT, t.getStatus(), "paymentId se ne poklapa");
        }
        if (t.getStatus().isFinal()) {
            if (t.getStatus() == report.status()) {
                return new Outcome(Result.UNCHANGED, t.getStatus(), null);
            }
            log.warn("Plugin {} javlja {} za transakciju {} koja je već {}", code, report.status(), pspTransactionId,
                    t.getStatus());
            return new Outcome(Result.CONFLICT, t.getStatus(), "Transakcija je već u završnom statusu");
        }

        Instant now = Instant.now(clock);
        TransactionStatus from = t.getStatus();
        if (t.getPaymentId() == null) {
            // init je uspeo kod plugina, ali Core nije dobio odgovor (timeout): podaci stižu sada
            t.setPaymentId(report.paymentId());
            t.setStan(report.stan());
            t.setPspTimestamp(micros(report.pspTimestamp()));
        }
        t.setStatus(report.status());
        t.setGlobalTransactionId(report.globalTransactionId());
        t.setAcquirerTimestamp(micros(report.acquirerTimestamp()));
        t.setUpdatedAt(now);
        events.save(TransactionEvent.builder()
                .transaction(t)
                .fromStatus(from)
                .toStatus(report.status())
                .source(EventSource.PLUGIN)
                .detail(detail)
                .occurredAt(now)
                .build());
        log.info("Transakcija {}: {} -> {} ({})", pspTransactionId, from, report.status(), detail);
        return new Outcome(Result.APPLIED, report.status(), null);
    }

    private static Instant micros(Instant value) {
        return value == null ? null : value.truncatedTo(ChronoUnit.MICROS);
    }
}
