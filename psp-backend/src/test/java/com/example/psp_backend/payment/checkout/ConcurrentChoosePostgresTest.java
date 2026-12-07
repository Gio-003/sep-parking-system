package com.example.psp_backend.payment.checkout;

import com.example.psp_backend.payment.checkout.CheckoutService.Choice;
import com.example.psp_backend.payment.support.PaymentFixture;
import com.example.psp_backend.payment.support.PluginWireMock;
import com.example.psp_backend.payment.transaction.PspTransaction;
import com.example.psp_backend.payment.transaction.TransactionEventRepository;
import com.example.psp_backend.payment.transaction.TransactionStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.example.psp_backend.payment.support.PaymentFixture.FORM_URL;
import static com.example.psp_backend.payment.support.PaymentFixture.stubPluginOk;
import static com.example.psp_backend.payment.support.PluginWireMock.SERVER;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Više istovremenih izbora iste metode nad pravim PostgreSQL-om: svi dobijaju istu formu,
 * transakcija jednom prelazi u REDIRECTED i ima jedan događaj za taj prelaz.
 */
@SpringBootTest(properties = "spring.jpa.hibernate.ddl-auto=create")
@Testcontainers(disabledWithoutDocker = true)
class ConcurrentChoosePostgresTest {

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
    private CheckoutService checkout;
    @Autowired
    private TransactionEventRepository events;

    @Test
    void istovremeniIzborIsteMetodeDajeIstuFormu() throws Exception {
        SERVER.resetAll();
        PspTransaction tx = fixture.transaction(fixture.parking(), "ORD-RACE");
        stubPluginOk(tx.getPspTransactionId());

        CountDownLatch start = new CountDownLatch(1);
        List<Future<Choice>> futures = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        try {
            for (int i = 0; i < THREADS; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return checkout.choose(tx.getPspTransactionId(), "CARD");
                }));
            }
            start.countDown();
            for (Future<Choice> f : futures) {
                assertThat(f.get().paymentUrl()).isEqualTo(FORM_URL);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(fixture.reload(tx).getStatus()).isEqualTo(TransactionStatus.REDIRECTED);
        assertThat(events.findByTransactionIdOrderByIdAsc(tx.getId()))
                .filteredOn(e -> e.getToStatus() == TransactionStatus.REDIRECTED).hasSize(1);
    }
}
