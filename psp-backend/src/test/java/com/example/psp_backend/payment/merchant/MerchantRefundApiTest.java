package com.example.psp_backend.payment.merchant;

import com.example.psp_backend.common.util.ApiKeyGenerator;
import com.example.psp_backend.model.Client;
import com.example.psp_backend.payment.support.PaymentFixture;
import com.example.psp_backend.payment.support.PluginWireMock;
import com.example.psp_backend.payment.transaction.PluginStatusReconciler;
import com.example.psp_backend.payment.transaction.PluginStatusReport;
import com.example.psp_backend.payment.transaction.PspTransaction;
import com.example.psp_backend.payment.transaction.TransactionEvent;
import com.example.psp_backend.payment.transaction.TransactionEventRepository;
import com.example.psp_backend.payment.transaction.TransactionStatus;
import com.example.psp_backend.payment.transaction.TransactionTransitions;
import com.example.psp_backend.payment.webhook.WebhookDeliveryRepository;
import com.example.psp_backend.repository.ClientRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.util.List;

import static com.example.psp_backend.payment.support.PaymentFixture.PAYMENT_ID;
import static com.example.psp_backend.payment.support.PluginWireMock.SERVER;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class MerchantRefundApiTest {

    private static final String API_KEY = "parking-api-key-0123456789abcdefghijklmnop";
    private static final String OTHER_KEY = "drugi-prodavac-kljuc-0123456789abcdefghij";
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
    private ClientRepository clients;
    @Autowired
    private TransactionTransitions transitions;
    @Autowired
    private TransactionEventRepository events;
    @Autowired
    private WebhookDeliveryRepository deliveries;
    @Autowired
    private PluginStatusReconciler reconciler;

    private Client parking;

    @BeforeEach
    void setUp() {
        SERVER.resetAll();
        parking = fixture.parking();
        parking.setApiKeyHash(ApiKeyGenerator.sha256(API_KEY));
        parking = clients.save(parking);
        Client other = fixture.merchant("MRC-other", true, "{\"acquirerMerchantId\":\"BANK-MRC-OTHER\"}");
        other.setApiKeyHash(ApiKeyGenerator.sha256(OTHER_KEY));
        clients.save(other);
    }

    @AfterEach
    void tearDown() {
        fixture.cleanUp();
    }

    @Test
    void plugin200OdmahRefundiraIUpisujePrelaze() throws Exception {
        PspTransaction t = paid("ORD-1");
        stubRefund(t, 200, "REFUNDED");

        refund("MRC-parking", API_KEY, t).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REFUNDED"));
        refund("MRC-parking", API_KEY, t).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REFUNDED"));

        PspTransaction saved = fixture.reload(t);
        assertThat(saved.getStatus()).isEqualTo(TransactionStatus.REFUNDED);
        List<String> refundSteps = events.findByTransactionIdOrderByIdAsc(saved.getId()).stream()
                .filter(e -> e.getToStatus() == TransactionStatus.REFUND_PENDING
                        || e.getToStatus() == TransactionStatus.REFUNDED)
                .map(MerchantRefundApiTest::step)
                .toList();
        assertThat(refundSteps).containsExactly("SUCCESS->REFUND_PENDING/MERCHANT",
                "REFUND_PENDING->REFUNDED/PLUGIN");
        assertThat(deliveries.findByTransactionId(saved.getId())).hasSize(3);
        SERVER.verify(1, postRequestedFor(urlEqualTo("/card/api/payments/" + t.getPspTransactionId() + "/refund")));
    }

    @Test
    void plugin202OstajeRefundPending() throws Exception {
        PspTransaction t = paid("ORD-2");
        stubRefund(t, 202, "REFUND_PENDING");

        refund("MRC-parking", API_KEY, t).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("REFUND_PENDING"));
        refund("MRC-parking", API_KEY, t).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("REFUND_PENDING"));

        assertThat(fixture.reload(t).getStatus()).isEqualTo(TransactionStatus.REFUND_PENDING);
        SERVER.verify(2, postRequestedFor(urlEqualTo("/card/api/payments/" + t.getPspTransactionId() + "/refund")));
    }

    @Test
    void pluginDolePaGoreReconcilerZavrsavaRefundaciju() throws Exception {
        PspTransaction t = paid("ORD-5");
        SERVER.stubFor(post(urlEqualTo("/card/api/payments/" + t.getPspTransactionId() + "/refund"))
                .willReturn(aResponse().withStatus(500)));

        refund("MRC-parking", API_KEY, t).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("REFUND_PENDING"));
        assertThat(fixture.reload(t).getStatus()).isEqualTo(TransactionStatus.REFUND_PENDING);

        SERVER.resetAll();
        stubRefund(t, 200, "REFUNDED");
        reconciler.run();

        assertThat(fixture.reload(t).getStatus()).isEqualTo(TransactionStatus.REFUNDED);
        SERVER.verify(1, postRequestedFor(urlEqualTo("/card/api/payments/" + t.getPspTransactionId() + "/refund")));
    }

    @Test
    void samoSuccessISamoSvojaTransakcija() throws Exception {
        PspTransaction redirected = fixture.redirected(parking, "ORD-3");
        refund("MRC-parking", API_KEY, redirected).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Refundacija je moguća samo za SUCCESS"));

        PspTransaction paid = paid("ORD-4");
        refund("MRC-other", OTHER_KEY, paid).andExpect(status().isNotFound());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/v1/transactions/{id}/refund", paid.getPspTransactionId()))
                .andExpect(status().isUnauthorized());
        assertThat(fixture.reload(paid).getStatus()).isEqualTo(TransactionStatus.SUCCESS);
    }

    private PspTransaction paid(String orderId) {
        PspTransaction t = fixture.redirected(parking, orderId);
        transitions.applyPluginStatus(t.getPspTransactionId(), "CARD", new PluginStatusReport(
                TransactionStatus.SUCCESS, PAYMENT_ID, "000042", Instant.parse("2026-12-06T10:00:00.123456Z"),
                GTX, Instant.parse("2026-12-06T10:01:05.123456Z")), "CARD");
        return fixture.reload(t);
    }

    private static void stubRefund(PspTransaction t, int http, String pluginStatus) {
        SERVER.stubFor(post(urlEqualTo("/card/api/payments/" + t.getPspTransactionId() + "/refund"))
                .willReturn(aResponse().withStatus(http).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"pspTransactionId":"%s","status":"%s","paymentId":"%s",
                                 "globalTransactionId":"%s","acquirerTimestamp":"2026-12-06T10:01:05.123456Z"}
                                """.formatted(t.getPspTransactionId(), pluginStatus, PAYMENT_ID, GTX))));
    }

    private ResultActions refund(String merchantId, String apiKey, PspTransaction t) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .post("/api/v1/transactions/{id}/refund", t.getPspTransactionId())
                .header("X-Merchant-Id", merchantId).header("X-Api-Key", apiKey));
    }

    private static String step(TransactionEvent e) {
        return e.getFromStatus() + "->" + e.getToStatus() + "/" + e.getSource();
    }
}
