package com.example.psp_backend.payment.internal;

import com.example.psp_backend.model.Client;
import com.example.psp_backend.payment.support.PaymentFixture;
import com.example.psp_backend.payment.support.PluginWireMock;
import com.example.psp_backend.payment.transaction.EventSource;
import com.example.psp_backend.payment.transaction.PspTransaction;
import com.example.psp_backend.payment.transaction.TransactionEventRepository;
import com.example.psp_backend.payment.transaction.TransactionStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.util.UUID;

import static com.example.psp_backend.payment.support.PaymentFixture.PAYMENT_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class InternalStatusApiTest {

    private static final String TOKEN = "test-card-plugin-token-0123456789abcdef";
    private static final String GTX = "9d2e5f1a-0c1b-4a7e-8f3d-2b1c0a9e8d7f";

    @DynamicPropertySource
    static void plugin(DynamicPropertyRegistry registry) {
        PluginWireMock.register(registry);
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private PaymentFixture fixture;
    @Autowired
    private TransactionEventRepository events;

    private Client parking;
    private PspTransaction tx;

    @BeforeEach
    void setUp() {
        parking = fixture.parking();
        tx = fixture.redirected(parking, "ORD-1");
    }

    @AfterEach
    void tearDown() {
        fixture.cleanUp();
    }

    private static String body(String method, String status, String paymentId, String gtx) {
        return """
                {"method":"%s","status":"%s","paymentId":%s,"stan":"000042",
                 "pspTimestamp":"2026-12-06T10:00:00.123456Z","globalTransactionId":%s,
                 "acquirerTimestamp":%s}""".formatted(method, status,
                paymentId == null ? "null" : "\"" + paymentId + "\"",
                gtx == null ? "null" : "\"" + gtx + "\"",
                gtx == null ? "null" : "\"2026-12-06T10:01:05.123456Z\"");
    }

    private ResultActions report(UUID id, String json) throws Exception {
        return mvc.perform(post("/api/internal/transactions/{id}/status", id).header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    @Test
    void uspehSeUpisujeIPonovljenoJavljanjeNistaNeMenja() throws Exception {
        report(tx.getPspTransactionId(), body("CARD", "SUCCESS", PAYMENT_ID, GTX))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"));

        PspTransaction saved = fixture.reload(tx);
        assertThat(saved.getStatus()).isEqualTo(TransactionStatus.SUCCESS);
        assertThat(saved.getGlobalTransactionId()).isEqualTo(GTX);
        assertThat(saved.getAcquirerTimestamp()).isEqualTo(Instant.parse("2026-12-06T10:01:05.123456Z"));
        assertThat(events.findByTransactionIdOrderByIdAsc(tx.getId())).last().satisfies(e -> {
            assertThat(e.getFromStatus()).isEqualTo(TransactionStatus.REDIRECTED);
            assertThat(e.getToStatus()).isEqualTo(TransactionStatus.SUCCESS);
            assertThat(e.getSource()).isEqualTo(EventSource.PLUGIN);
            assertThat(e.getDetail()).isEqualTo("CARD");
        });
        long eventCount = events.count();

        report(tx.getPspTransactionId(), body("CARD", "SUCCESS", PAYMENT_ID, GTX)).andExpect(status().isOk());
        assertThat(events.count()).isEqualTo(eventCount);

        report(tx.getPspTransactionId(), body("CARD", "FAILED", PAYMENT_ID, GTX))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Transakcija je već u završnom statusu"));
        assertThat(fixture.reload(tx).getStatus()).isEqualTo(TransactionStatus.SUCCESS);
    }

    @Test
    void refundiranPosleSuccessIliRefundPending() throws Exception {
        report(tx.getPspTransactionId(), body("CARD", "SUCCESS", PAYMENT_ID, GTX)).andExpect(status().isOk());
        report(tx.getPspTransactionId(), body("CARD", "REFUNDED", PAYMENT_ID, GTX))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"));
        assertThat(fixture.reload(tx).getStatus()).isEqualTo(TransactionStatus.REFUNDED);

        PspTransaction pending = fixture.redirected(parking, "ORD-R");
        report(pending.getPspTransactionId(), body("CARD", "SUCCESS", PAYMENT_ID, GTX)).andExpect(status().isOk());
        PspTransaction waiting = fixture.reload(pending);
        waiting.setStatus(TransactionStatus.REFUND_PENDING);
        fixture.save(waiting);
        report(pending.getPspTransactionId(), body("CARD", "REFUNDED", PAYMENT_ID, GTX))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"));
        report(pending.getPspTransactionId(), body("CARD", "SUCCESS", PAYMENT_ID, GTX))
                .andExpect(status().isConflict());
        assertThat(fixture.reload(pending).getStatus()).isEqualTo(TransactionStatus.REFUNDED);
    }

    @Test
    void odbijenoIstekloIGreskaBezGlobalTransactionId() throws Exception {
        report(tx.getPspTransactionId(), body("CARD", "EXPIRED", PAYMENT_ID, null)).andExpect(status().isOk());
        assertThat(fixture.reload(tx).getStatus()).isEqualTo(TransactionStatus.EXPIRED);
        assertThat(fixture.reload(tx).getGlobalTransactionId()).isNull();

        PspTransaction failed = fixture.redirected(parking, "ORD-2");
        report(failed.getPspTransactionId(), body("CARD", "FAILED", PAYMENT_ID, GTX)).andExpect(status().isOk());
        assertThat(fixture.reload(failed).getStatus()).isEqualTo(TransactionStatus.FAILED);
        PspTransaction error = fixture.redirected(parking, "ORD-3");
        report(error.getPspTransactionId(), body("CARD", "ERROR", PAYMENT_ID, null)).andExpect(status().isOk());
        assertThat(fixture.reload(error).getStatus()).isEqualTo(TransactionStatus.ERROR);
    }

    @Test
    void nepoznataTransakcijaDaje404() throws Exception {
        report(UUID.randomUUID(), body("CARD", "SUCCESS", PAYMENT_ID, GTX))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Transakcija ne postoji"));
    }

    @Test
    void transakcijaBezIzabraneMetodeIliSaDrugimPaymentIdDaje409() throws Exception {
        PspTransaction noMethod = fixture.transaction(parking, "ORD-2");
        report(noMethod.getPspTransactionId(), body("CARD", "SUCCESS", PAYMENT_ID, GTX))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Transakcija se ne plaća ovim načinom plaćanja"));

        report(tx.getPspTransactionId(), body("CARD", "SUCCESS", UUID.randomUUID().toString(), GTX))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("paymentId se ne poklapa"));
        assertThat(fixture.reload(tx).getStatus()).isEqualTo(TransactionStatus.REDIRECTED);
    }

    @Test
    void izgubljenOdgovorNaInitPodaciStizuSaStatusom() throws Exception {
        // metoda je izabrana, ali Core nikad nije dobio odgovor plugina (nema paymentId ni URL)
        PspTransaction claimed = fixture.reload(fixture.transaction(parking, "ORD-2"));
        claimed.setPaymentMethod("CARD");
        fixture.save(claimed);

        report(claimed.getPspTransactionId(), body("CARD", "EXPIRED", PAYMENT_ID, null)).andExpect(status().isOk());
        PspTransaction saved = fixture.reload(claimed);
        assertThat(saved.getStatus()).isEqualTo(TransactionStatus.EXPIRED);
        assertThat(saved.getPaymentId()).isEqualTo(PAYMENT_ID);
        assertThat(saved.getStan()).isEqualTo("000042");
    }

    @Test
    void neispravnoJavljanjeDaje400() throws Exception {
        for (String json : new String[]{
                body("CARD", "PENDING", PAYMENT_ID, null),
                body("CARD", "REDIRECTED", PAYMENT_ID, null),
                body("CARD", "INITIATED", PAYMENT_ID, null),
                body("CARD", "SUCCESS", PAYMENT_ID, null),
                "{\"status\":\"SUCCESS\"}",
                "nije json"}) {
            report(tx.getPspTransactionId(), json).andExpect(status().isBadRequest());
        }
        assertThat(fixture.reload(tx).getStatus()).isEqualTo(TransactionStatus.REDIRECTED);
    }

    @Test
    void pluginNeSmeDaJaviZaDruguMetoduIBezTokenaDaje401() throws Exception {
        report(tx.getPspTransactionId(), body("QR", "SUCCESS", PAYMENT_ID, GTX))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Plugin sme da javlja samo za svoj način plaćanja"));
        mvc.perform(post("/api/internal/transactions/{id}/status", tx.getPspTransactionId())
                        .contentType(MediaType.APPLICATION_JSON).content(body("CARD", "SUCCESS", PAYMENT_ID, GTX)))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/internal/transactions/{id}/status", tx.getPspTransactionId())
                        .header("X-Internal-Token", "pogresan-token-0123456789abcdef0123456789")
                        .contentType(MediaType.APPLICATION_JSON).content(body("CARD", "SUCCESS", PAYMENT_ID, GTX)))
                .andExpect(status().isUnauthorized());
        assertThat(fixture.reload(tx).getStatus()).isEqualTo(TransactionStatus.REDIRECTED);
    }
}
