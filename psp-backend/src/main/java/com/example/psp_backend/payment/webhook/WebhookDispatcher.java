package com.example.psp_backend.payment.webhook;

import com.example.psp_backend.payment.webhook.WebhookDeliveryStore.Claimed;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.example.psp_backend.common.tls.OutboundTls;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Šalje webhook-ove iz outbox-a. Na svaki takt preuzme dospele isporuke (do broja slobodnih
 * niti) i šalje ih paralelno u ograničenom pool-u ({@code psp.webhook.pool-size}), sa najviše
 * {@code max-in-flight-per-client} istovremenih slanja po klijentu i rokom {@code timeout}
 * (5 s) po slanju. Spor ili oboren endpoint jednog klijenta tako zauzme najviše svoj limit
 * niti, a ostali klijenti dobijaju webhook bez čekanja.
 * <p>
 * Sa više instanci PSP-a svaka ima svoj ID; preuzimanje je FOR UPDATE SKIP LOCKED + zakup, pa
 * se ista isporuka ne šalje dvaput istovremeno. Limit po klijentu važi po instanci.
 */
@Component
public class WebhookDispatcher {

    private static final Logger log = LoggerFactory.getLogger(WebhookDispatcher.class);

    private final String instanceId = "psp-" + UUID.randomUUID();
    private final WebhookDeliveryStore store;
    private final ClientWebhookRepository webhooks;
    private final WebhookSecretCipher cipher;
    private final WebhookProperties properties;
    private final Clock clock;
    private final PinnedHttpSender sender;
    private final ThreadPoolExecutor pool;
    private final ScheduledExecutorService watchdog;
    private final AtomicInteger inFlight = new AtomicInteger();
    /** preuzimanja u toku (takt ili ponovno preuzimanje) */
    private final AtomicInteger busy = new AtomicInteger();
    /** zakazano ponovno preuzimanje (posle završenog slanja), da se ne čeka sledeći takt */
    private final AtomicBoolean redispatchPending = new AtomicBoolean();
    private final ExecutorService redispatcher;
    private final Map<Long, AtomicInteger> inFlightPerClient = new ConcurrentHashMap<>();

    public WebhookDispatcher(WebhookDeliveryStore store, ClientWebhookRepository webhooks, WebhookSecretCipher cipher,
                             WebhookTargetGuard guard, WebhookProperties properties, Clock clock,
                             OutboundTls tls) {
        this.store = store;
        this.webhooks = webhooks;
        this.cipher = cipher;
        this.properties = properties;
        this.clock = clock;
        AtomicInteger threadNo = new AtomicInteger();
        this.pool = new ThreadPoolExecutor(properties.poolSize(), properties.poolSize(), 60, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(), r -> {
            Thread t = new Thread(r, "webhook-" + threadNo.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
        this.pool.allowCoreThreadTimeOut(true);
        this.watchdog = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "webhook-timeout");
            t.setDaemon(true);
            return t;
        });
        this.redispatcher = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "webhook-redispatch");
            t.setDaemon(true);
            return t;
        });
        this.sender = new PinnedHttpSender(guard, watchdog, tls.context().getSocketFactory(),
                Math.max(100, properties.poolSize()), Math.max(20, properties.poolSize()));
    }

    public String instanceId() {
        return instanceId;
    }

    @Scheduled(fixedDelayString = "${psp.webhook.dispatch-interval-ms:1000}")
    public void tick() {
        try {
            dispatch();
        } catch (RuntimeException e) {
            log.error("Preuzimanje webhook isporuka nije uspelo", e);
        }
    }

    /** jedan takt: preuzmi koliko ima slobodnih niti i pošalji asinhrono; vraća broj preuzetih */
    public int dispatch() {
        busy.incrementAndGet();
        try {
            return claimAndSubmit();
        } finally {
            busy.decrementAndGet();
        }
    }

    /** jedno preuzimanje u isto vreme po instanci, da limit po klijentu ne prekorače dva istovremena */
    private synchronized int claimAndSubmit() {
        int free = properties.poolSize() - inFlight.get();
        if (free <= 0) {
            return 0;
        }
        Instant now = Instant.now(clock);
        var claimed = store.claim(instanceId, now, free, this::freeSlots);
        for (Claimed c : claimed) {
            inFlight.incrementAndGet();
            inFlightPerClient.computeIfAbsent(c.clientId(), id -> new AtomicInteger()).incrementAndGet();
            pool.execute(() -> {
                try {
                    send(c);
                } catch (RuntimeException e) {
                    log.error("Slanje webhook-a {} nije uspelo", c.eventId(), e);
                } finally {
                    inFlightPerClient.get(c.clientId()).decrementAndGet();
                    inFlight.decrementAndGet();
                    requestRedispatch();
                }
            });
        }
        return claimed.size();
    }

    /**
     * Oslobođena nit odmah preuzima sledeće dospele isporuke (umesto da čeka takt), pa klijent sa
     * mnogo događaja nije ograničen na limit po taktu. Zahtevi se spajaju: najviše jedno čeka.
     */
    private void requestRedispatch() {
        if (redispatchPending.compareAndSet(false, true)) {
            try {
                redispatcher.execute(() -> {
                    busy.incrementAndGet();
                    try {
                        redispatchPending.set(false);
                        tick();
                    } finally {
                        busy.decrementAndGet();
                    }
                });
            } catch (RejectedExecutionException e) {
                redispatchPending.set(false);   // gašenje
            }
        }
    }

    /** čeka da se završe sva započeta slanja i ponovna preuzimanja (testovi i gašenje) */
    public boolean awaitIdle(long timeoutMs) throws InterruptedException {
        long end = System.currentTimeMillis() + timeoutMs;
        while (inFlight.get() > 0 || redispatchPending.get() || busy.get() > 0) {
            if (System.currentTimeMillis() > end) {
                return false;
            }
            Thread.sleep(20);
        }
        return true;
    }

    private int freeSlots(Long clientId) {
        AtomicInteger used = inFlightPerClient.get(clientId);
        return properties.maxInFlightPerClient() - (used == null ? 0 : used.get());
    }

    private void send(Claimed c) {
        Optional<ClientWebhook> webhook = webhooks.findByClientId(c.clientId());
        String url = webhook.map(ClientWebhook::getUrl).orElse(null);
        String secretEnc = webhook.map(ClientWebhook::getSecretEnc).orElse(null);
        if (url == null || secretEnc == null || !cipher.isConfigured()) {
            store.recordFailure(c, instanceId, Instant.now(clock), "webhook nije podešen");
            return;
        }
        String secret;
        try {
            secret = cipher.decrypt(secretEnc, c.clientId());
        } catch (IllegalStateException e) {
            store.recordFailure(c, instanceId, Instant.now(clock), "tajna se ne može dešifrovati");
            return;
        }
        byte[] body = c.payload().getBytes(StandardCharsets.UTF_8);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put(WebhookSigner.EVENT_ID_HEADER, c.eventId().toString());
        headers.put(WebhookSigner.SIGNATURE_HEADER,
                WebhookSigner.signature(secret, Instant.now(clock).getEpochSecond(), body));

        PinnedHttpSender.Response response;
        try {
            response = sender.post(URI.create(url), headers, body, properties.timeout());
        } catch (IllegalArgumentException e) {
            response = new PinnedHttpSender.Response(-1, "neispravan URL");
        }
        Instant now = Instant.now(clock);
        if (response.is2xx()) {
            store.recordSuccess(c, instanceId, now);
            log.info("Webhook {} isporučen (klijent id={})", c.eventId(), c.clientId());
        } else {
            store.recordFailure(c, instanceId, now,
                    response.status() > 0 ? "HTTP " + response.status() : response.error());
        }
    }

    @PreDestroy
    void shutdown() throws InterruptedException {
        redispatcher.shutdown();
        pool.shutdown();
        pool.awaitTermination(properties.timeout().toMillis() + 1000, TimeUnit.MILLISECONDS);
        watchdog.shutdownNow();
        try {
            sender.close();
        } catch (IOException e) {
            log.debug("Zatvaranje HTTP klijenta za webhook", e);
        }
    }
}
