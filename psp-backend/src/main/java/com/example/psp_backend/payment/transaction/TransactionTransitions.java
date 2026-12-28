package com.example.psp_backend.payment.transaction;

import com.example.psp_backend.payment.webhook.WebhookOutbox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Jedino mesto gde se menja status transakcije. Svaki prelaz, u istoj DB transakciji:
 * menja status (atomski UPDATE sa uslovom na trenutno stanje, ili pod zaključanim redom),
 * upisuje audit događaj (PCI DSS 10) i, za završni status, webhook događaj u outbox.
 * Sporedne efekte upisuje samo zahtev čiji je prelaz prošao, pa istovremeni pokušaji ne
 * dupliraju ni trag ni webhook.
 */
@Service
public class TransactionTransitions {

    private static final Logger log = LoggerFactory.getLogger(TransactionTransitions.class);

    /** ishod javljanja plugina */
    public enum Result { APPLIED, UNCHANGED, NOT_FOUND, CONFLICT }

    public record Outcome(Result result, TransactionStatus status, String message) {
    }

    private final PspTransactionRepository transactions;
    private final TransactionEventRepository events;
    private final WebhookOutbox outbox;
    private final Clock clock;

    public TransactionTransitions(PspTransactionRepository transactions, TransactionEventRepository events,
                                  WebhookOutbox outbox, Clock clock) {
        this.transactions = transactions;
        this.events = events;
        this.outbox = outbox;
        this.clock = clock;
    }

    @Transactional
    public boolean claimMethod(Long id, String code, Instant now) {
        return transactions.claimMethod(id, code, now) == 1;
    }

    @Transactional
    public boolean releaseMethod(Long id, String code, Instant now) {
        return transactions.releaseMethod(id, code, now) == 1;
    }

    @Transactional
    public boolean markRedirected(Long id, String code, String paymentId, String paymentUrl, String stan,
                                  Instant pspTimestamp, Instant now) {
        if (transactions.markRedirected(id, code, paymentId, paymentUrl, stan, pspTimestamp, now) != 1) {
            return false;
        }
        record(transactions.getReferenceById(id), TransactionStatus.INITIATED, TransactionStatus.REDIRECTED,
                EventSource.CHECKOUT, code, now);
        return true;
    }

    @Transactional
    public boolean markInitError(Long id, String code, String reason, Instant now) {
        if (transactions.markInitError(id, code, now) != 1) {
            return false;
        }
        PspTransaction t = transactions.findById(id).orElseThrow();
        record(t, TransactionStatus.INITIATED, TransactionStatus.ERROR, EventSource.PLUGIN, code + ": " + reason, now);
        outbox.enqueue(t, now);
        log.warn("Transakcija {} je u ERROR: plugin {} je odbio init ({})", t.getPspTransactionId(), code, reason);
        return true;
    }

    @Transactional
    public boolean expire(Long id, Instant now) {
        if (transactions.expire(id, now) != 1) {
            return false;
        }
        PspTransaction t = transactions.findById(id).orElseThrow();
        record(t, TransactionStatus.INITIATED, TransactionStatus.EXPIRED, EventSource.SYSTEM,
                "Rok za izbor načina plaćanja je istekao", now);
        outbox.enqueue(t, now);
        log.info("Transakcija {} je istekla", t.getPspTransactionId());
        return true;
    }

    /**
     * Završni status koji javlja plugin ((b) ili upit Core-a). Red se zaključava, pa istovremena
     * javljanja ne mogu oba da promene status. Plugin sme da menja samo transakciju za koju je
     * izabrana njegova metoda; isti završni status ponovo ništa ne menja, drugi je konflikt.
     *
     * @param code   metoda plugina koji javlja (iz njegovog tokena)
     * @param detail kratko poreklo za audit, npr. "CARD" ili "CARD (upit Core-a)"
     */
    @Transactional
    public Outcome applyPluginStatus(UUID pspTransactionId, String code, PluginStatusReport report, String detail) {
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
        if (report.status() == TransactionStatus.REFUNDED) {
            return applyRefunded(t, code, report, detail);
        }
        if (t.getStatus() == TransactionStatus.REFUND_PENDING || t.getStatus() == TransactionStatus.REFUNDED) {
            log.warn("Plugin {} javlja {} za transakciju {} koja je u refundaciji ({})", code, report.status(),
                    pspTransactionId, t.getStatus());
            return new Outcome(Result.CONFLICT, t.getStatus(), "Transakcija je već u završnom statusu");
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
        transactions.saveAndFlush(t);
        record(t, from, report.status(), EventSource.PLUGIN, detail, now);
        outbox.enqueue(t, now);
        log.info("Transakcija {}: {} -> {} ({})", pspTransactionId, from, report.status(), detail);
        return new Outcome(Result.APPLIED, report.status(), null);
    }

    /**
     * SUCCESS → REFUND_PENDING na zahtev prodavca. Ponovljen zahtev na već REFUND_PENDING ili
     * REFUNDED ništa ne menja.
     */
    @Transactional
    public Outcome startRefund(UUID pspTransactionId, Long clientId) {
        PspTransaction t = transactions.findForUpdate(pspTransactionId).orElse(null);
        if (t == null || !clientId.equals(t.getClient().getId())) {
            return new Outcome(Result.NOT_FOUND, null, "Transakcija ne postoji");
        }
        if (t.getStatus() == TransactionStatus.REFUNDED || t.getStatus() == TransactionStatus.REFUND_PENDING) {
            return new Outcome(Result.UNCHANGED, t.getStatus(), null);
        }
        if (t.getStatus() != TransactionStatus.SUCCESS) {
            return new Outcome(Result.CONFLICT, t.getStatus(), "Refundacija je moguća samo za SUCCESS");
        }
        Instant now = Instant.now(clock);
        t.setStatus(TransactionStatus.REFUND_PENDING);
        t.setUpdatedAt(now);
        transactions.saveAndFlush(t);
        record(t, TransactionStatus.SUCCESS, TransactionStatus.REFUND_PENDING, EventSource.MERCHANT,
                "refund", now);
        outbox.enqueue(t, now);
        log.info("Transakcija {}: SUCCESS -> REFUND_PENDING", pspTransactionId);
        return new Outcome(Result.APPLIED, TransactionStatus.REFUND_PENDING, null);
    }

    /** REFUND_PENDING (ili SUCCESS ako je plugin javio REFUNDED pre Core-a) → REFUNDED. */
    @Transactional
    public Outcome completeRefund(UUID pspTransactionId, String detail) {
        PspTransaction t = transactions.findForUpdate(pspTransactionId).orElse(null);
        if (t == null) {
            return new Outcome(Result.NOT_FOUND, null, "Transakcija ne postoji");
        }
        return applyRefunded(t, t.getPaymentMethod(), new PluginStatusReport(TransactionStatus.REFUNDED,
                t.getPaymentId(), t.getStan(), t.getPspTimestamp(), t.getGlobalTransactionId(),
                t.getAcquirerTimestamp()), detail);
    }

    private Outcome applyRefunded(PspTransaction t, String code, PluginStatusReport report, String detail) {
        UUID pspTransactionId = t.getPspTransactionId();
        if (!code.equals(t.getPaymentMethod())) {
            return new Outcome(Result.CONFLICT, t.getStatus(), "Transakcija se ne plaća ovim načinom plaćanja");
        }
        if (t.getPaymentId() != null && report.paymentId() != null && !t.getPaymentId().equals(report.paymentId())) {
            return new Outcome(Result.CONFLICT, t.getStatus(), "paymentId se ne poklapa");
        }
        if (t.getStatus() == TransactionStatus.REFUNDED) {
            return new Outcome(Result.UNCHANGED, t.getStatus(), null);
        }
        if (t.getStatus() != TransactionStatus.SUCCESS && t.getStatus() != TransactionStatus.REFUND_PENDING) {
            log.warn("Plugin {} javlja REFUNDED za transakciju {} koja je {}", code, pspTransactionId, t.getStatus());
            return new Outcome(Result.CONFLICT, t.getStatus(), "Refundacija je moguća samo za SUCCESS");
        }
        Instant now = Instant.now(clock);
        if (t.getStatus() == TransactionStatus.SUCCESS) {
            t.setStatus(TransactionStatus.REFUND_PENDING);
            t.setUpdatedAt(now);
            transactions.saveAndFlush(t);
            record(t, TransactionStatus.SUCCESS, TransactionStatus.REFUND_PENDING, EventSource.PLUGIN, detail, now);
            outbox.enqueue(t, now);
        }
        if (report.globalTransactionId() != null) {
            t.setGlobalTransactionId(report.globalTransactionId());
        }
        if (report.acquirerTimestamp() != null) {
            t.setAcquirerTimestamp(micros(report.acquirerTimestamp()));
        }
        t.setStatus(TransactionStatus.REFUNDED);
        t.setUpdatedAt(now);
        transactions.saveAndFlush(t);
        record(t, TransactionStatus.REFUND_PENDING, TransactionStatus.REFUNDED, EventSource.PLUGIN, detail, now);
        outbox.enqueue(t, now);
        log.info("Transakcija {}: REFUND_PENDING -> REFUNDED ({})", pspTransactionId, detail);
        return new Outcome(Result.APPLIED, TransactionStatus.REFUNDED, null);
    }

    private void record(PspTransaction t, TransactionStatus from, TransactionStatus to, EventSource source,
                        String detail, Instant now) {
        events.save(TransactionEvent.builder()
                .transaction(t)
                .fromStatus(from)
                .toStatus(to)
                .source(source)
                .detail(detail.length() > 255 ? detail.substring(0, 255) : detail)
                .occurredAt(now)
                .build());
    }

    private static Instant micros(Instant value) {
        return value == null ? null : value.truncatedTo(ChronoUnit.MICROS);
    }
}
