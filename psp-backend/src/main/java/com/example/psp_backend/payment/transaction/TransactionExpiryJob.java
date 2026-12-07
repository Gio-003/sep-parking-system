package com.example.psp_backend.payment.transaction;

import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Transakcije u kojima kupac nije izabrao način plaćanja do {@code expiresAt} prelaze u EXPIRED.
 * Checkout to radi i sam kad ga kupac otvori (lenjo); ovaj posao pokriva kupce koji se ne vrate.
 * Bezbedan je i sa više instanci, jer je svaki prelaz atomski UPDATE (jedna instanca uspe).
 */
@Component
public class TransactionExpiryJob {

    static final int BATCH = 100;

    private final PspTransactionRepository transactions;
    private final TransactionTransitions transitions;
    private final Clock clock;

    public TransactionExpiryJob(PspTransactionRepository transactions, TransactionTransitions transitions, Clock clock) {
        this.transactions = transactions;
        this.transitions = transitions;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${psp.transactions.expiry-job-interval-ms:60000}",
            initialDelayString = "${psp.transactions.expiry-job-interval-ms:60000}")
    public void run() {
        Instant now = Instant.now(clock);
        List<Long> ids;
        do {
            ids = transactions.findIdsToExpire(now, PageRequest.of(0, BATCH));
            ids.forEach(id -> transitions.expire(id, now));
        } while (ids.size() == BATCH);
    }
}
