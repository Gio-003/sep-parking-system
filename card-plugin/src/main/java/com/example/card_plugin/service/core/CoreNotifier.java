package com.example.card_plugin.service.core;

import com.example.card_plugin.config.CoreProperties;
import com.example.card_plugin.dto.core.CoreStatusNotification;
import com.example.card_plugin.model.CardPayment;
import com.example.card_plugin.model.CoreNotifyResult;
import com.example.card_plugin.repository.CardPaymentRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;

/**
 * (b) Javlja završni status Core-u. Šalje se stanje iz baze (ne iz callback-a), pa svi pokušaji
 * nose isti sadržaj. Posle definitivnog odgovora Core-a ({@code coreNotifiedAt}) više ne šalje.
 * <p>
 * {@link #notifyAsync} pokušava do {@code card.core.notify-max-attempts} puta sa rastućom pauzom;
 * ako ni tada ne uspe, status ponovo šalje reconciler.
 */
@Slf4j
@Service
public class CoreNotifier {

    private final CardPaymentRepository repository;
    private final CoreClient coreClient;
    private final CoreProperties properties;
    private final TaskExecutor executor;
    private final Clock clock;

    public CoreNotifier(CardPaymentRepository repository, CoreClient coreClient, CoreProperties properties,
                        TaskExecutor coreNotifyExecutor, Clock clock) {
        this.repository = repository;
        this.coreClient = coreClient;
        this.properties = properties;
        this.executor = coreNotifyExecutor;
        this.clock = clock;
    }

    /** Šalje u pozadini, sa ponavljanjem. Pozivati posle commit-a završnog statusa. */
    public void notifyAsync(Long paymentRowId) {
        executor.execute(() -> deliver(paymentRowId, properties.notifyMaxAttempts()));
    }

    /**
     * Šalje sinhrono, najviše {@code attempts} puta (povratak kupca: jedan pokušaj pre preusmerenja).
     *
     * @return true ako je Core definitivno odgovorio (ili je to već ranije uradio)
     */
    public boolean deliver(Long paymentRowId, int attempts) {
        Duration backoff = properties.notifyBackoff();
        for (int attempt = 1; attempt <= attempts; attempt++) {
            Optional<CardPayment> row = repository.findById(paymentRowId);
            if (row.isEmpty() || !row.get().getStatus().isFinal()) {
                log.error("Javljanje Core-u za red {}: nema završnog statusa", paymentRowId);
                return false;
            }
            CardPayment payment = row.get();
            if (payment.getCoreNotifiedAt() != null) {
                return true;
            }
            repository.incrementCoreNotifyAttempts(paymentRowId);
            Optional<CoreNotifyResult> result =
                    coreClient.sendStatus(payment.getPspTransactionId(), CoreStatusNotification.from(payment));
            if (result.isPresent()) {
                record(payment, result.get());
                return true;
            }
            if (attempt < attempts && !sleep(backoff)) {
                return false;
            }
            backoff = backoff.multipliedBy(2);
        }
        log.warn("Status {} nije isporučen Core-u posle {} pokušaja; ponoviće reconciler",
                repository.findById(paymentRowId).map(CardPayment::getPspTransactionId).orElse(null), attempts);
        return false;
    }

    private void record(CardPayment payment, CoreNotifyResult result) {
        repository.markCoreNotified(payment.getId(), result, clock.instant());
        switch (result) {
            case ACCEPTED -> log.info("Status {} ({}) isporučen Core-u", payment.getPspTransactionId(),
                    payment.getStatus());
            case CONFLICT -> log.warn("Core za {} već ima drugi završni status (poslat {}); ne ponavlja se",
                    payment.getPspTransactionId(), payment.getStatus());
            case NOT_FOUND -> log.error("Core ne zna za transakciju {} (poslat {}); ne ponavlja se",
                    payment.getPspTransactionId(), payment.getStatus());
            default -> {
            }
        }
    }

    private static boolean sleep(Duration duration) {
        try {
            Thread.sleep(duration.toMillis());
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
