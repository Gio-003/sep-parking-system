package com.example.psp_backend.payment.webhook;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.ToIntFunction;

/**
 * Preuzimanje isporuka (zakup) i upis ishoda slanja. Svaka metoda je kratka DB transakcija;
 * samo slanje je van nje.
 */
@Component
public class WebhookDeliveryStore {

    private static final Logger log = LoggerFactory.getLogger(WebhookDeliveryStore.class);
    private static final int ROUNDS = 3;

    /** preuzeta isporuka; podaci potrebni za slanje (bez lenjih veza) */
    public record Claimed(Long id, Long clientId, UUID eventId, String payload, int attempts) {
    }

    private final WebhookDeliveryRepository deliveries;
    private final WebhookProperties properties;

    public WebhookDeliveryStore(WebhookDeliveryRepository deliveries, WebhookProperties properties) {
        this.deliveries = deliveries;
        this.properties = properties;
    }

    /**
     * Preuzima do {@code max} dospelih isporuka za ovu instancu, poštujući slobodna mesta po
     * klijentu ({@code freeSlots}). Redovi se zaključavaju sa FOR UPDATE SKIP LOCKED i dobijaju
     * zakup ({@code lockedUntil}, {@code lockedBy}), pa ih druga instanca ne preuzima ni posle
     * commit-a. Klijent bez slobodnog mesta se isključuje iz upita, pa njegove isporuke ne
     * zauzimaju prozor ostalima.
     */
    @Transactional
    public List<Claimed> claim(String instanceId, Instant now, int max, ToIntFunction<Long> freeSlots) {
        List<Claimed> claimed = new ArrayList<>();
        Map<Long, Integer> taken = new HashMap<>();
        Set<Long> busy = new HashSet<>();
        busy.add(-1L);   // "not in" sa praznom listom nije ispravan SQL
        Set<Long> seen = new HashSet<>();
        for (int round = 0; round < ROUNDS && claimed.size() < max; round++) {
            List<WebhookDelivery> due = deliveries.lockDue(now, busy, PageRequest.of(0, properties.batchSize()));
            boolean progress = false;
            for (WebhookDelivery d : due) {
                if (claimed.size() >= max) {
                    break;
                }
                if (!seen.add(d.getId())) {
                    continue;
                }
                Long clientId = d.getClient().getId();
                int used = taken.getOrDefault(clientId, 0);
                if (used >= freeSlots.applyAsInt(clientId)) {
                    busy.add(clientId);
                    continue;
                }
                d.setLockedUntil(now.plus(properties.lease()));
                d.setLockedBy(instanceId);
                taken.put(clientId, used + 1);
                if (used + 1 >= freeSlots.applyAsInt(clientId)) {
                    busy.add(clientId);
                }
                claimed.add(new Claimed(d.getId(), clientId, d.getEventId(), d.getPayload(), d.getAttempts()));
                progress = true;
            }
            if (due.size() < properties.batchSize() || !progress && busy.size() <= 1) {
                break;
            }
        }
        return claimed;
    }

    @Transactional
    public void recordSuccess(Claimed c, String instanceId, Instant now) {
        WebhookDelivery d = owned(c, instanceId);
        if (d == null) {
            return;
        }
        d.setStatus(WebhookDeliveryStatus.DELIVERED);
        d.setAttempts(c.attempts() + 1);
        d.setLastAttemptAt(now);
        d.setLastResult("HTTP 2xx");
        d.setDeliveredAt(now);
        release(d);
    }

    /** neuspeli pokušaj: sledeći po rasporedu, ili FAILED kad su pokušaji potrošeni */
    @Transactional
    public void recordFailure(Claimed c, String instanceId, Instant now, String result) {
        WebhookDelivery d = owned(c, instanceId);
        if (d == null) {
            return;
        }
        int attempts = c.attempts() + 1;
        d.setAttempts(attempts);
        d.setLastAttemptAt(now);
        d.setLastResult(result.length() > 100 ? result.substring(0, 100) : result);
        if (attempts >= properties.maxAttempts()) {
            d.setStatus(WebhookDeliveryStatus.FAILED);
            log.warn("Webhook {} (transakcija id={}, klijent id={}) nije isporučen posle {} pokušaja, poslednji: {}. "
                            + "Prodavac status može da sazna upitom GET /api/v1/transactions.",
                    c.eventId(), d.getTransaction().getId(), c.clientId(), attempts, d.getLastResult());
        } else {
            Duration delay = properties.retryDelays().get(attempts - 1);
            d.setNextAttemptAt(now.plus(delay));
            log.info("Webhook {} pokušaj {} nije uspeo ({}), sledeći za {}", c.eventId(), attempts, d.getLastResult(), delay);
        }
        release(d);
    }

    /** red, ako ga ova instanca još drži (zakup nije istekao pa ga preuzela druga) */
    private WebhookDelivery owned(Claimed c, String instanceId) {
        WebhookDelivery d = deliveries.findById(c.id()).orElse(null);
        if (d == null || d.getStatus() != WebhookDeliveryStatus.PENDING || !instanceId.equals(d.getLockedBy())
                || d.getAttempts() != c.attempts()) {
            log.warn("Webhook {}: zakup je izgubljen, ishod slanja se ne upisuje", c.eventId());
            return null;
        }
        return d;
    }

    private static void release(WebhookDelivery d) {
        d.setLockedUntil(null);
        d.setLockedBy(null);
    }
}
