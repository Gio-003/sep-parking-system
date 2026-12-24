package com.example.psp_backend.payment.transaction;

import com.example.psp_backend.model.Client;
import com.example.psp_backend.payment.support.PaymentFixture;
import com.example.psp_backend.payment.support.PluginWireMock;
import com.example.psp_backend.payment.transaction.TransactionTransitions.Outcome;
import com.example.psp_backend.payment.transaction.TransactionTransitions.Result;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.example.psp_backend.payment.support.PaymentFixture.PAYMENT_ID;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Nad pravim PostgreSQL-om: istovremena javljanja različitih završnih statusa (SELECT … FOR
 * UPDATE) i upit reconcilera ({@code nulls first}).
 */
@SpringBootTest(properties = "spring.jpa.hibernate.ddl-auto=create")
@Testcontainers(disabledWithoutDocker = true)
class PluginStatusPostgresTest {

    private static final int THREADS = 8;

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
    private PspTransactionRepository transactions;
    @Autowired
    private TransactionEventRepository events;

    @AfterEach
    void tearDown() {
        fixture.cleanUp();
    }

    @Test
    void istovremenaJavljanjaMenjajuStatusSamoJednom() throws Exception {
        PspTransaction tx = fixture.redirected(fixture.parking(), "ORD-RACE");
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Outcome>> futures = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        try {
            for (int i = 0; i < THREADS; i++) {
                TransactionStatus status = i % 2 == 0 ? TransactionStatus.SUCCESS : TransactionStatus.FAILED;
                futures.add(pool.submit(() -> {
                    start.await();
                    return transitions.applyPluginStatus(tx.getPspTransactionId(), "CARD", new PluginStatusReport(status, PAYMENT_ID,
                            null, null, "GTX-1", Instant.now()), "CARD");
                }));
            }
            start.countDown();
            List<Outcome> outcomes = new ArrayList<>();
            for (Future<Outcome> f : futures) {
                outcomes.add(f.get());
            }
            assertThat(outcomes).filteredOn(o -> o.result() == Result.APPLIED).hasSize(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(events.findByTransactionIdOrderByIdAsc(tx.getId()))
                .filteredOn(e -> e.getToStatus().isFinal()).hasSize(1);
    }

    @Test
    void upitReconcileraRadiNaPostgresu() {
        Client parking = fixture.parking();
        PspTransaction checked = fixture.redirected(parking, "ORD-A");
        checked.setUpdatedAt(Instant.now().minus(Duration.ofMinutes(30)));
        checked.setPluginCheckedAt(Instant.now().minus(Duration.ofMinutes(10)));
        fixture.save(checked);
        PspTransaction never = fixture.redirected(parking, "ORD-B");
        never.setUpdatedAt(Instant.now().minus(Duration.ofMinutes(25)));
        fixture.save(never);

        Instant now = Instant.now();
        List<Long> ids = transactions.findRedirectedToCheck(now.minus(Duration.ofMinutes(20)),
                now.minus(Duration.ofMinutes(5)), PageRequest.of(0, 10));
        assertThat(ids).containsExactly(never.getId(), checked.getId());
    }
}
