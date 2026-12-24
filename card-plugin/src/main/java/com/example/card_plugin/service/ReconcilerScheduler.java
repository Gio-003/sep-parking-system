package com.example.card_plugin.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Pokreće {@link Reconciler} po rasporedu. Isključuje se sa {@code card.reconciler.enabled=false}
 * (testovi). Za KO sa više instanci: dodati ShedLock na {@link #run()}.
 */
@Slf4j
@Component
@EnableScheduling
@ConditionalOnProperty(prefix = "card.reconciler", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ReconcilerScheduler {

    private final Reconciler reconciler;

    public ReconcilerScheduler(Reconciler reconciler) {
        this.reconciler = reconciler;
    }

    @Scheduled(initialDelayString = "${card.reconciler.interval:30s}", fixedDelayString = "${card.reconciler.interval:30s}")
    public void run() {
        try {
            reconciler.reconcileOnce();
        } catch (RuntimeException e) {
            // npr. baza nedostupna; sledeći prolaz pokušava ponovo
            log.error("Reconciler prolaz nije uspeo", e);
        }
    }
}
