package com.example.psp_backend.payment.webhook;

import com.example.psp_backend.model.Client;
import com.example.psp_backend.payment.support.PaymentFixture;
import com.example.psp_backend.payment.support.PluginWireMock;
import com.example.psp_backend.payment.transaction.PluginStatusReport;
import com.example.psp_backend.payment.transaction.PspTransaction;
import com.example.psp_backend.payment.transaction.TransactionStatus;
import com.example.psp_backend.payment.transaction.TransactionTransitions;
import com.example.psp_backend.payment.webhook.WebhookDeliveryStore.Claimed;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.example.psp_backend.payment.support.PaymentFixture.PAYMENT_ID;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Preuzimanje webhook isporuka nad pravim PostgreSQL-om, kao da PSP ima dve instance:
 * FOR UPDATE SKIP LOCKED + zakup znače da se nijedna isporuka ne preuzme dvaput i da instanca
 * ne čeka na redove koje drži druga.
 */
@SpringBootTest(properties = {"spring.jpa.hibernate.ddl-auto=create", "spring.jpa.show-sql=true"})
@Testcontainers(disabledWithoutDocker = true)
@ExtendWith(OutputCaptureExtension.class)
class WebhookClaimPostgresTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @DynamicPropertySource
    static void plugin(DynamicPropertyRegistry registry) {
        PluginWireMock.register(registry);
    }

    @Autowired
    private PaymentFixture fixture;
    @Autowired
    private TransactionTransitions transitions;
    @Autowired
    private WebhookDeliveryStore store;
    @Autowired
    private WebhookDeliveryRepository deliveries;
    @Autowired
    private TransactionTemplate tx;

    @AfterEach
    void tearDown() {
        fixture.cleanUp();
    }

    private void createDeliveries(int clients, int perClient) {
        for (int c = 0; c < clients; c++) {
            Client client = fixture.merchant("MRC-pg-" + c, true, "{\"acquirerMerchantId\":\"B-1\"}");
            for (int i = 0; i < perClient; i++) {
                PspTransaction t = fixture.redirected(client, "ORD-" + i);
                transitions.applyPluginStatus(t.getPspTransactionId(), "CARD", new PluginStatusReport(
                        TransactionStatus.SUCCESS, PAYMENT_ID, null, null, "GTX", Instant.now()), "CARD");
            }
        }
    }

    @Test
    void dveInstanceNikadNePreuzimajuIstuIsporuku(CapturedOutput output) throws Exception {
        createDeliveries(4, 10);
        Set<Long> all = new HashSet<>();
        List<Long> duplicates = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 20 && all.size() < 40; round++) {
                CountDownLatch start = new CountDownLatch(1);
                List<Future<List<Claimed>>> futures = new ArrayList<>();
                for (String instance : new String[]{"instanca-A", "instanca-B"}) {
                    futures.add(pool.submit(() -> {
                        start.await();
                        return store.claim(instance, Instant.now(), 7, clientId -> 100);
                    }));
                }
                start.countDown();
                for (Future<List<Claimed>> f : futures) {
                    for (Claimed c : f.get()) {
                        if (!all.add(c.id())) {
                            duplicates.add(c.id());
                        }
                    }
                }
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(duplicates).isEmpty();
        assertThat(all).hasSize(40);
        assertThat(deliveries.findAll()).allSatisfy(d -> assertThat(d.getLockedBy()).startsWith("instanca-"));
        // Hibernate na Postgres-u zaključava sa FOR NO KEY UPDATE (dovoljno, ne dira strane ključeve)
        assertThat(output.getAll().toLowerCase()).containsPattern("from webhook_delivery .* for (no key )?update of [a-z0-9_]+ skip locked");
    }

    @Test
    void zakljucanRedSePreskaceBezCekanja() throws Exception {
        createDeliveries(1, 3);
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        List<Long> heldIds = new ArrayList<>();
        ExecutorService other = Executors.newSingleThreadExecutor();
        try {
            // druga instanca je usred preuzimanja: drži zaključan prvi red, transakcija nije gotova
            Future<?> holder = other.submit(() -> tx.executeWithoutResult(s -> {
                deliveries.lockDue(Instant.now(), Set.of(-1L), PageRequest.of(0, 1))
                        .forEach(d -> heldIds.add(d.getId()));
                locked.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

            long start = System.nanoTime();
            List<Claimed> claimed = store.claim("instanca-A", Instant.now(), 10, clientId -> 100);
            long ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

            assertThat(ms).isLessThan(2_000);
            assertThat(claimed).hasSize(2).extracting(Claimed::id).doesNotContainAnyElementsOf(heldIds);
            release.countDown();
            holder.get(10, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            other.shutdownNow();
        }
    }
}
