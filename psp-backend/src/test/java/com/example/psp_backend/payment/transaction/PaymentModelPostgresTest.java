package com.example.psp_backend.payment.transaction;

import com.example.psp_backend.model.Client;
import com.example.psp_backend.repository.ClientRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;

import static com.example.psp_backend.payment.support.TestClients.NOW;
import static com.example.psp_backend.payment.support.TestClients.client;
import static com.example.psp_backend.payment.support.TestClients.transaction;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Šema nad pravim PostgreSQL-om (uuid, numeric(19,4), timestamptz, jedinstveni ključevi).
 * Bez Dockera se preskače. ddl-auto=create (ne create-drop) da JVM ne visi na brisanju šeme
 * kad se kontejner već ugasi.
 */
@SpringBootTest(properties = "spring.jpa.hibernate.ddl-auto=create")
@Testcontainers(disabledWithoutDocker = true)
class PaymentModelPostgresTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    private ClientRepository clients;
    @Autowired
    private PspTransactionRepository transactions;

    @Test
    void semaRadiNaPostgresu() {
        Client parking = clients.save(client("MRC-pg"));
        PspTransaction saved = transactions.saveAndFlush(transaction(parking, "ORD-PG-1")
                .amount(new BigDecimal("99.99")).pspTimestamp(NOW).build());

        PspTransaction read = transactions.findByPspTransactionId(saved.getPspTransactionId()).orElseThrow();
        assertThat(read.getAmount()).isEqualByComparingTo("99.99");
        assertThat(read.getPspTimestamp()).isEqualTo(NOW);

        assertThatThrownBy(() -> transactions.saveAndFlush(transaction(parking, "ORD-PG-1").build()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
