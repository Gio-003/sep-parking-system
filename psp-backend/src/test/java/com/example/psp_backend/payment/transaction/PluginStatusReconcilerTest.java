package com.example.psp_backend.payment.transaction;

import com.example.psp_backend.model.Client;
import com.example.psp_backend.payment.support.PaymentFixture;
import com.example.psp_backend.payment.support.PluginWireMock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Duration;
import java.time.Instant;

import static com.example.psp_backend.payment.support.PaymentFixture.PAYMENT_ID;
import static com.example.psp_backend.payment.support.PluginWireMock.SERVER;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class PluginStatusReconcilerTest {

    @DynamicPropertySource
    static void plugin(DynamicPropertyRegistry registry) {
        PluginWireMock.register(registry);
    }

    @Autowired
    private PaymentFixture fixture;
    @Autowired
    private PluginStatusReconciler reconciler;
    @Autowired
    private TransactionEventRepository events;

    private Client parking;

    @BeforeEach
    void setUp() {
        SERVER.resetAll();
        parking = fixture.parking();
    }

    @AfterEach
    void tearDown() {
        fixture.cleanUp();
    }

    /** REDIRECTED pre {@code age} */
    private PspTransaction redirectedAgo(String orderId, Duration age) {
        PspTransaction t = fixture.redirected(parking, orderId);
        t.setUpdatedAt(Instant.now().minus(age));
        return fixture.save(t);
    }

    private static void stubStatus(PspTransaction t, String status) {
        SERVER.stubFor(get(urlEqualTo("/card/api/payments/" + t.getPspTransactionId()))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("""
                        {"pspTransactionId":"%s","status":"%s","paymentId":"%s",
                         "globalTransactionId":"9d2e5f1a-0c1b-4a7e-8f3d-2b1c0a9e8d7f",
                         "acquirerTimestamp":"2026-12-06T10:01:05.123456Z"}"""
                        .formatted(t.getPspTransactionId(), status, PAYMENT_ID))));
    }

    @Test
    void staraRedirectedTransakcijaDobijaStatusOdPlugina() {
        PspTransaction old = redirectedAgo("ORD-1", Duration.ofMinutes(21));
        stubStatus(old, "SUCCESS");

        reconciler.run();

        PspTransaction saved = fixture.reload(old);
        assertThat(saved.getStatus()).isEqualTo(TransactionStatus.SUCCESS);
        assertThat(saved.getGlobalTransactionId()).isEqualTo("9d2e5f1a-0c1b-4a7e-8f3d-2b1c0a9e8d7f");
        assertThat(events.findByTransactionIdOrderByIdAsc(saved.getId())).last().satisfies(e -> {
            assertThat(e.getSource()).isEqualTo(EventSource.PLUGIN);
            assertThat(e.getDetail()).isEqualTo("CARD (upit Core-a)");
        });
        SERVER.verify(1, getRequestedFor(urlEqualTo("/card/api/payments/" + old.getPspTransactionId()))
                .withHeader("X-Internal-Token", equalTo("test-card-plugin-token-0123456789abcdef")));
    }

    @Test
    void novijeTransakcijeIOneBezIshodaOstaju() {
        PspTransaction fresh = redirectedAgo("ORD-1", Duration.ofMinutes(19));
        PspTransaction pending = redirectedAgo("ORD-2", Duration.ofMinutes(25));
        PspTransaction unknown = redirectedAgo("ORD-3", Duration.ofMinutes(25));
        PspTransaction broken = redirectedAgo("ORD-4", Duration.ofMinutes(25));
        stubStatus(pending, "PENDING");
        SERVER.stubFor(get(urlEqualTo("/card/api/payments/" + unknown.getPspTransactionId()))
                .willReturn(aResponse().withStatus(404)));
        SERVER.stubFor(get(urlEqualTo("/card/api/payments/" + broken.getPspTransactionId()))
                .willReturn(aResponse().withStatus(500)));

        reconciler.run();

        for (PspTransaction t : new PspTransaction[]{fresh, pending, unknown, broken}) {
            assertThat(fixture.reload(t).getStatus()).isEqualTo(TransactionStatus.REDIRECTED);
        }
        SERVER.verify(0, getRequestedFor(urlEqualTo("/card/api/payments/" + fresh.getPspTransactionId())));
        assertThat(fixture.reload(pending).getPluginCheckedAt()).isNotNull();

        // ista transakcija se ne pita ponovo pre redirected-recheck-every (5 min)
        reconciler.run();
        SERVER.verify(1, getRequestedFor(urlEqualTo("/card/api/payments/" + pending.getPspTransactionId())));
        SERVER.verify(3, getRequestedFor(urlPathMatching("/card/api/payments/.*")));
    }

    @Test
    void konfliktSaVecZavrsenomTransakcijomNistaNeMenja() {
        PspTransaction old = redirectedAgo("ORD-1", Duration.ofMinutes(21));
        stubStatus(old, "FAILED");
        // u međuvremenu je stiglo (b) sa uspehom
        PspTransaction done = fixture.reload(old);
        done.setStatus(TransactionStatus.SUCCESS);
        fixture.save(done);

        reconciler.run();

        assertThat(fixture.reload(old).getStatus()).isEqualTo(TransactionStatus.SUCCESS);
        SERVER.verify(0, getRequestedFor(urlPathMatching("/card/api/payments/.*")));
    }

    @Test
    void refundPendingPonovoSaljeRefundPluginu() {
        PspTransaction t = fixture.redirected(parking, "ORD-R");
        t.setStatus(TransactionStatus.SUCCESS);
        t.setGlobalTransactionId("9d2e5f1a-0c1b-4a7e-8f3d-2b1c0a9e8d7f");
        t.setAcquirerTimestamp(Instant.parse("2026-12-06T10:01:05.123456Z"));
        t.setStatus(TransactionStatus.REFUND_PENDING);
        fixture.save(t);
        stubStatus(t, "SUCCESS");
        SERVER.stubFor(post(urlEqualTo("/card/api/payments/" + t.getPspTransactionId() + "/refund"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"pspTransactionId":"%s","status":"REFUNDED","paymentId":"%s",
                                 "globalTransactionId":"9d2e5f1a-0c1b-4a7e-8f3d-2b1c0a9e8d7f",
                                 "acquirerTimestamp":"2026-12-06T10:01:05.123456Z"}
                                """.formatted(t.getPspTransactionId(), PAYMENT_ID))));

        reconciler.run();

        assertThat(fixture.reload(t).getStatus()).isEqualTo(TransactionStatus.REFUNDED);
        SERVER.verify(1, postRequestedFor(urlEqualTo("/card/api/payments/" + t.getPspTransactionId() + "/refund")));
    }
}
