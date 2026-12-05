package com.example.card_plugin.repository;

import com.example.card_plugin.model.CardPayment;
import com.example.card_plugin.model.CardPaymentStatus;
import com.example.card_plugin.service.StanGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.UUID;

import static com.example.card_plugin.support.TestPayments.ACQUIRER_MERCHANT_ID;
import static com.example.card_plugin.support.TestPayments.payment;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class CardPaymentRepositoryTest {

    @Autowired
    private CardPaymentRepository repository;
    @Autowired
    private StanGenerator stanGenerator;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void cuvaRedINalaziGaPoSvaTriKljuca() {
        Instant ts = Instant.parse("2026-12-02T10:00:00.123456Z");
        String stan = stanGenerator.next();
        UUID paymentId = UUID.randomUUID();
        CardPayment saved = repository.save(payment(stan, ts).paymentId(paymentId).build());

        assertThat(saved.getStatus()).isEqualTo(CardPaymentStatus.INITIATED);
        assertThat(saved.getVersion()).isNotNull();
        assertThat(repository.findByPspTransactionId(saved.getPspTransactionId())).isPresent();
        assertThat(repository.findByPaymentId(paymentId)).isPresent();
        assertThat(repository.findByAcquirerMerchantIdAndStanAndPspTimestamp(ACQUIRER_MERCHANT_ID, stan, ts))
                .get().extracting(CardPayment::getId).isEqualTo(saved.getId());
    }

    @Test
    void istiPspTransactionIdNeMozeDvaput() {
        Instant ts = Instant.parse("2026-12-02T10:00:01Z");
        CardPayment first = repository.save(payment(stanGenerator.next(), ts).build());

        assertThatThrownBy(() -> repository.saveAndFlush(payment(stanGenerator.next(), ts)
                .pspTransactionId(first.getPspTransactionId()).build()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void istaTrojkaMerchantStanTimestampNeMozeDvaput() {
        Instant ts = Instant.parse("2026-12-02T10:00:02Z");
        String stan = stanGenerator.next();
        repository.save(payment(stan, ts).build());

        assertThatThrownBy(() -> repository.saveAndFlush(payment(stan, ts).build()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void stanJeSestCifaraIKreceIspocetkaPosle999999() {
        assertThat(stanGenerator.next()).matches("\\d{6}");

        jdbcTemplate.execute("ALTER SEQUENCE card_stan_seq RESTART WITH 999999");
        assertThat(stanGenerator.next()).isEqualTo("999999");
        assertThat(stanGenerator.next()).isEqualTo("000001");
        assertThat(stanGenerator.next()).isEqualTo("000002");
    }
}
