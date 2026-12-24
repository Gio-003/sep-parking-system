package com.example.card_plugin.repository;

import com.example.card_plugin.model.CardPayment;
import com.example.card_plugin.service.StanGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;

import static com.example.card_plugin.support.TestPayments.ACQUIRER_MERCHANT_ID;
import static com.example.card_plugin.support.TestPayments.payment;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Šema i sekvenca nad pravim PostgreSQL-om: schema.sql mora da radi i na Postgres-u, ne samo
 * na H2. Bez Dockera se test preskače. ddl-auto=create (ne create-drop) da JVM ne visi na
 * brisanju šeme kad se kontejner već ugasi.
 */
@SpringBootTest(properties = "spring.jpa.hibernate.ddl-auto=create")
@Testcontainers(disabledWithoutDocker = true)
class CardPaymentPostgresTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    private CardPaymentRepository repository;
    @Autowired
    private StanGenerator stanGenerator;

    @Test
    void paralelniPoziviDobijajuRazliciteStanove() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<String>> calls = IntStream.range(0, 200)
                    .<Callable<String>>mapToObj(i -> stanGenerator::next).toList();
            Set<String> stans = new HashSet<>();
            for (Future<String> f : pool.invokeAll(calls)) {
                stans.add(f.get());
            }
            assertThat(stans).hasSize(200).allMatch(s -> s.matches("\\d{6}"));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void pspTimestampSeCuvaUMikrosekundamaIUparujeSe() {
        Instant ts = Instant.parse("2026-12-02T10:00:00.123456Z");
        String stan = stanGenerator.next();
        repository.save(payment(stan, ts).build());

        assertThat(repository.findByAcquirerMerchantIdAndStanAndPspTimestamp(ACQUIRER_MERCHANT_ID, stan, ts))
                .get().extracting(CardPayment::getPspTimestamp).isEqualTo(ts);
    }

    @Test
    void jedinstveniKljuceviVazeNaPostgresu() {
        Instant ts = Instant.parse("2026-12-02T10:00:05Z");
        String stan = stanGenerator.next();
        CardPayment first = repository.save(payment(stan, ts).build());

        assertThatThrownBy(() -> repository.saveAndFlush(payment(stan, ts).build()))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> repository.saveAndFlush(payment(stanGenerator.next(), ts)
                .pspTransactionId(first.getPspTransactionId()).build()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
