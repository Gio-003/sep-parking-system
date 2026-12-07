package com.example.psp_backend.payment.transaction;

import com.example.psp_backend.model.Client;
import com.example.psp_backend.repository.ClientRepository;
import com.example.psp_backend.payment.transaction.TransactionService.InitCommand;
import com.example.psp_backend.payment.transaction.TransactionService.InitResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.example.psp_backend.payment.support.TestClients.client;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Istovremeni init sa istim merchantOrderId nad pravim PostgreSQL-om: tačno jedan zahtev pravi
 * transakciju, ostali dobijaju istu kao ponovljenu (jedinstveni ključ + ponovno čitanje).
 */
@SpringBootTest(properties = "spring.jpa.hibernate.ddl-auto=create")
@Testcontainers(disabledWithoutDocker = true)
class ConcurrentInitPostgresTest {

    private static final int THREADS = 12;

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    private TransactionService service;
    @Autowired
    private ClientRepository clients;
    @Autowired
    private PspTransactionRepository transactions;
    @Autowired
    private TransactionEventRepository events;

    @Test
    void istovremeniInitSaIstimOrderIdPraviJednuTransakciju() throws Exception {
        Client parking = clients.save(client("MRC-concurrent"));
        InitCommand command = new InitCommand("ORD-RACE-1", new BigDecimal("250.00"), "RSD", Instant.now());

        CountDownLatch start = new CountDownLatch(1);
        List<Future<InitResult>> futures = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        try {
            for (int i = 0; i < THREADS; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return service.init(parking.getId(), command);
                }));
            }
            start.countDown();
            List<InitResult> results = new ArrayList<>();
            for (Future<InitResult> f : futures) {
                results.add(f.get());
            }

            assertThat(results).filteredOn(InitResult::created).hasSize(1);
            assertThat(results).extracting(r -> r.transaction().getPspTransactionId()).containsOnly(
                    results.get(0).transaction().getPspTransactionId());
        } finally {
            pool.shutdownNow();
        }
        assertThat(transactions.count()).isEqualTo(1);
        assertThat(events.count()).isEqualTo(1);
    }
}
