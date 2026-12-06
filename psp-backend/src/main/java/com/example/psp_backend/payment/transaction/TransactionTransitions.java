package com.example.psp_backend.payment.transaction;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Promene statusa transakcije zajedno sa audit događajem, u istoj DB transakciji. Događaj
 * upisuje samo zahtev čiji je UPDATE prošao, pa istovremeni pokušaji ne dupliraju trag.
 * <p>
 * Svaki prelaz u završni status ovde dobiće i webhook prema prodavcu (outbox, korak 8).
 */
@Service
public class TransactionTransitions {

    private static final Logger log = LoggerFactory.getLogger(TransactionTransitions.class);

    private final PspTransactionRepository transactions;
    private final TransactionEventRepository events;

    public TransactionTransitions(PspTransactionRepository transactions, TransactionEventRepository events) {
        this.transactions = transactions;
        this.events = events;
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
        record(id, TransactionStatus.INITIATED, TransactionStatus.REDIRECTED, EventSource.CHECKOUT, code, now);
        return true;
    }

    @Transactional
    public boolean markInitError(Long id, String code, String reason, Instant now) {
        if (transactions.markInitError(id, code, now) != 1) {
            return false;
        }
        record(id, TransactionStatus.INITIATED, TransactionStatus.ERROR, EventSource.PLUGIN, code + ": " + reason, now);
        log.warn("Transakcija id={} je u ERROR: plugin {} je odbio init ({})", id, code, reason);
        return true;
    }

    @Transactional
    public boolean expire(Long id, Instant now) {
        if (transactions.expire(id, now) != 1) {
            return false;
        }
        record(id, TransactionStatus.INITIATED, TransactionStatus.EXPIRED, EventSource.SYSTEM,
                "Rok za izbor načina plaćanja je istekao", now);
        log.info("Transakcija id={} je istekla", id);
        return true;
    }

    private void record(Long id, TransactionStatus from, TransactionStatus to, EventSource source, String detail,
                        Instant now) {
        events.save(TransactionEvent.builder()
                .transaction(transactions.getReferenceById(id))
                .fromStatus(from)
                .toStatus(to)
                .source(source)
                .detail(detail.length() > 255 ? detail.substring(0, 255) : detail)
                .occurredAt(now)
                .build());
    }
}
