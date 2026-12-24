package com.example.psp_backend.payment.webhook;

import com.example.psp_backend.common.util.TokenUtils;
import com.example.psp_backend.model.Client;
import com.example.psp_backend.model.Role;
import com.example.psp_backend.payment.support.PaymentFixture;
import com.example.psp_backend.payment.support.PluginWireMock;
import com.example.psp_backend.payment.transaction.PluginStatusReport;
import com.example.psp_backend.payment.transaction.PspTransaction;
import com.example.psp_backend.payment.transaction.TransactionStatus;
import com.example.psp_backend.payment.transaction.TransactionTransitions;
import com.example.psp_backend.repository.UserAccountRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static com.example.psp_backend.payment.support.DashboardUsers.bearer;
import static com.example.psp_backend.payment.support.DashboardUsers.save;
import static com.example.psp_backend.payment.support.PaymentFixture.PAYMENT_ID;
import static com.example.psp_backend.payment.support.PluginWireMock.SERVER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Bez dev profila (allow-private-hosts=false): interne adrese se odbijaju i pri čuvanju i pri slanju. */
@SpringBootTest(properties = "psp.webhook.allow-private-hosts=false")
@AutoConfigureMockMvc
class WebhookSsrfTest {

    @DynamicPropertySource
    static void plugin(DynamicPropertyRegistry registry) {
        PluginWireMock.register(registry);
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private PaymentFixture fixture;
    @Autowired
    private UserAccountRepository users;
    @Autowired
    private TokenUtils tokens;
    @Autowired
    private ClientWebhookRepository webhooks;
    @Autowired
    private WebhookSecretCipher cipher;
    @Autowired
    private TransactionTransitions transitions;
    @Autowired
    private WebhookDispatcher dispatcher;
    @Autowired
    private WebhookDeliveryRepository deliveries;

    @AfterEach
    void tearDown() throws InterruptedException {
        dispatcher.awaitIdle(10_000);
        users.deleteAll(users.findAll().stream().filter(u -> u.getUsername().endsWith("-user")).toList());
        fixture.cleanUp();
    }

    @Test
    void cuvanjeInternogUrlaSeOdbija() throws Exception {
        Client parking = fixture.parking();
        String token = bearer(tokens, save(users, "ssrf-user", Role.CLIENT, parking));
        for (String url : new String[]{"http://localhost:8085/hook", "http://127.0.0.1/hook", "http://10.0.0.5/hook",
                "http://169.254.169.254/latest/meta-data", "http://[::1]/hook", "http://[::ffff:127.0.0.1]/hook",
                "http://0.0.0.0/hook", "http://nepostojeci-host.invalid/hook"}) {
            mvc.perform(put("/api/client/webhook").header("Authorization", token)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"url\":\"" + url + "\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("Webhook URL nije dozvoljen: ")));
        }
        mvc.perform(put("/api/client/webhook").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"url\":\"https://203.0.113.10/hook\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void slanjeNaInternuAdresuSeOdbijaBezKonekcije() throws Exception {
        SERVER.resetAll();
        Client parking = fixture.parking();
        // URL upisan zaobilazno (npr. pre uvođenja provere, ili DNS se promenio posle čuvanja)
        webhooks.save(ClientWebhook.builder().client(parking).url(SERVER.baseUrl() + "/hook")
                .secretEnc(cipher.encrypt("whsec_x", parking.getId())).createdAt(Instant.now()).build());
        PspTransaction t = fixture.redirected(parking, "ORD-1");
        transitions.applyPluginStatus(t.getPspTransactionId(), "CARD", new PluginStatusReport(TransactionStatus.SUCCESS,
                PAYMENT_ID, null, null, "GTX", Instant.now()), "CARD");

        dispatcher.dispatch();
        assertThat(dispatcher.awaitIdle(5_000)).isTrue();

        WebhookDelivery d = deliveries.findByTransactionId(t.getId()).get(0);
        assertThat(d.getLastResult()).isEqualTo("nedozvoljena adresa");
        assertThat(d.getStatus()).isEqualTo(WebhookDeliveryStatus.PENDING);
        assertThat(SERVER.getAllServeEvents()).isEmpty();
    }
}
