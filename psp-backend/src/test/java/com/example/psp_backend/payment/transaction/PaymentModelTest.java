package com.example.psp_backend.payment.transaction;

import com.example.psp_backend.model.Client;
import com.example.psp_backend.payment.webhook.ClientWebhook;
import com.example.psp_backend.payment.webhook.ClientWebhookRepository;
import com.example.psp_backend.repository.ClientRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;

import static com.example.psp_backend.payment.support.TestClients.NOW;
import static com.example.psp_backend.payment.support.TestClients.client;
import static com.example.psp_backend.payment.support.TestClients.transaction;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Mapiranje novih entiteta i jedinstveni ključevi (H2 u PostgreSQL modu). */
@SpringBootTest
class PaymentModelTest {

    @Autowired
    private ClientRepository clients;
    @Autowired
    private PspTransactionRepository transactions;
    @Autowired
    private TransactionEventRepository events;
    @Autowired
    private ClientWebhookRepository webhooks;

    private Client parking;
    private Client other;

    @BeforeEach
    void setUp() {
        parking = clients.save(client("MRC-parking"));
        other = clients.save(client("MRC-other"));
    }

    @AfterEach
    void tearDown() {
        events.deleteAll();
        transactions.deleteAll();
        webhooks.deleteAll();
        clients.deleteAll();
    }

    @Test
    void transakcijaSeCuvaICitaPoJavnomId() {
        PspTransaction saved = transactions.save(transaction(parking, "ORD-1")
                .amount(new BigDecimal("1234.56")).currency("EUR").build());

        PspTransaction read = transactions.findByPspTransactionId(saved.getPspTransactionId()).orElseThrow();
        assertThat(read.getAmount()).isEqualByComparingTo("1234.56");
        assertThat(read.getCurrency()).isEqualTo("EUR");
        assertThat(read.getStatus()).isEqualTo(TransactionStatus.INITIATED);
        assertThat(read.getCreatedAt()).isEqualTo(NOW);
        assertThat(read.getPaymentMethod()).isNull();
    }

    @Test
    void istaPorudzbinaIstogProdavcaSeOdbija() {
        transactions.saveAndFlush(transaction(parking, "ORD-1").build());

        assertThatThrownBy(() -> transactions.saveAndFlush(transaction(parking, "ORD-1").build()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void istiMerchantOrderIdKodDrugogProdavcaJeDozvoljen() {
        transactions.saveAndFlush(transaction(parking, "ORD-1").build());
        transactions.saveAndFlush(transaction(other, "ORD-1").build());

        assertThat(transactions.findByClientIdAndMerchantOrderId(parking.getId(), "ORD-1")).isPresent();
        assertThat(transactions.findByClientIdAndMerchantOrderId(other.getId(), "ORD-1")).isPresent();
    }

    @Test
    void upitPoGlobalTransactionIdVidiSamoTransakcijeTogProdavca() {
        transactions.save(transaction(parking, "ORD-1").globalTransactionId("GTID-1").build());

        assertThat(transactions.findByClientIdAndGlobalTransactionId(parking.getId(), "GTID-1")).isPresent();
        assertThat(transactions.findByClientIdAndGlobalTransactionId(other.getId(), "GTID-1")).isEmpty();
    }

    @Test
    void dogadjajiSeCitajuRedomNastanka() {
        PspTransaction tx = transactions.save(transaction(parking, "ORD-1").build());
        events.save(TransactionEvent.builder().transaction(tx).toStatus(TransactionStatus.INITIATED)
                .source(EventSource.MERCHANT).occurredAt(NOW).build());
        events.save(TransactionEvent.builder().transaction(tx).fromStatus(TransactionStatus.INITIATED)
                .toStatus(TransactionStatus.REDIRECTED).source(EventSource.CHECKOUT).detail("CARD")
                .occurredAt(NOW.plusSeconds(10)).build());

        assertThat(events.findByTransactionIdOrderByIdAsc(tx.getId()))
                .extracting(TransactionEvent::getToStatus)
                .containsExactly(TransactionStatus.INITIATED, TransactionStatus.REDIRECTED);
    }

    @Test
    void prodavacImaNajviseJedanWebhook() {
        webhooks.saveAndFlush(ClientWebhook.builder().client(parking).createdAt(NOW).build());

        assertThatThrownBy(() -> webhooks.saveAndFlush(ClientWebhook.builder().client(parking).createdAt(NOW).build()))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(webhooks.findByClientId(parking.getId())).get()
                .extracting(ClientWebhook::getUrl, ClientWebhook::getSecretEnc).containsOnlyNulls();
    }

    @Test
    void zavrsniStatusi() {
        assertThat(TransactionStatus.values()).filteredOn(TransactionStatus::isFinal)
                .containsExactlyInAnyOrder(TransactionStatus.SUCCESS, TransactionStatus.FAILED,
                        TransactionStatus.ERROR, TransactionStatus.EXPIRED, TransactionStatus.REFUNDED);
    }
}
