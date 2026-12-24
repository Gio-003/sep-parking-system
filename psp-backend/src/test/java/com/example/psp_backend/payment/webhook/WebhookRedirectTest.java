package com.example.psp_backend.payment.webhook;

import com.example.psp_backend.model.Client;
import com.example.psp_backend.payment.support.PaymentFixture;
import com.example.psp_backend.payment.support.PluginWireMock;
import com.example.psp_backend.payment.transaction.PluginStatusReport;
import com.example.psp_backend.payment.transaction.PspTransaction;
import com.example.psp_backend.payment.transaction.TransactionStatus;
import com.example.psp_backend.payment.transaction.TransactionTransitions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Instant;

import static com.example.psp_backend.payment.support.PaymentFixture.PAYMENT_ID;
import static com.example.psp_backend.payment.support.PluginWireMock.SERVER;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prodavac odgovori 302 ka internoj adresi (169.254.169.254 ili interni servis): PSP ne prati
 * preusmerenje, pokušaj je neuspeh "HTTP 302". Interni cilj je ovde isti WireMock (dostupan,
 * jer testovi dozvoljavaju loopback), pa test vidi i da zahtev ka njemu nikad nije stigao.
 */
@SpringBootTest
class WebhookRedirectTest {

    @DynamicPropertySource
    static void plugin(DynamicPropertyRegistry registry) {
        PluginWireMock.register(registry);
    }

    @Autowired
    private PaymentFixture fixture;
    @Autowired
    private TransactionTransitions transitions;
    @Autowired
    private WebhookDispatcher dispatcher;
    @Autowired
    private WebhookDeliveryRepository deliveries;
    @Autowired
    private ClientWebhookRepository webhooks;
    @Autowired
    private WebhookSecretCipher cipher;

    @AfterEach
    void tearDown() throws InterruptedException {
        dispatcher.awaitIdle(10_000);
        fixture.cleanUp();
    }

    @Test
    void preusmerenjeKaPrivatnojAdresiSeNePrati() throws Exception {
        SERVER.resetAll();
        String internal = "http://127.0.0.1:" + SERVER.port() + "/interno/admin";
        for (String location : new String[]{internal, "http://169.254.169.254/latest/meta-data/"}) {
            SERVER.resetAll();
            SERVER.stubFor(post(urlEqualTo("/hook")).willReturn(aResponse().withStatus(302).withHeader("Location", location)));
            SERVER.stubFor(post(urlPathMatching("/interno/.*")).willReturn(aResponse().withStatus(200)));

            Client parking = fixture.parking();
            webhooks.save(ClientWebhook.builder().client(parking).url(SERVER.baseUrl() + "/hook")
                    .secretEnc(cipher.encrypt("whsec_x", parking.getId())).createdAt(Instant.now()).build());
            PspTransaction t = fixture.redirected(parking, "ORD-1");
            transitions.applyPluginStatus(t.getPspTransactionId(), "CARD", new PluginStatusReport(
                    TransactionStatus.SUCCESS, PAYMENT_ID, null, null, "GTX", Instant.now()), "CARD");

            dispatcher.dispatch();
            assertThat(dispatcher.awaitIdle(10_000)).isTrue();

            WebhookDelivery d = deliveries.findByTransactionId(t.getId()).get(0);
            assertThat(d.getStatus()).isEqualTo(WebhookDeliveryStatus.PENDING);
            assertThat(d.getLastResult()).isEqualTo("HTTP 302");
            assertThat(SERVER.findAll(anyRequestedFor(urlPathMatching("/interno/.*")))).isEmpty();
            assertThat(SERVER.findAll(anyRequestedFor(urlEqualTo("/hook")))).hasSize(1);
            fixture.cleanUp();
        }
    }
}
