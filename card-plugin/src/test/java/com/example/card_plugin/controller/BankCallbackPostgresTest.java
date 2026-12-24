package com.example.card_plugin.controller;

import com.example.card_plugin.model.CardPayment;
import com.example.card_plugin.model.CardPaymentStatus;
import com.example.card_plugin.repository.CardPaymentRepository;
import com.example.card_plugin.service.StanGenerator;
import com.example.card_plugin.support.TestPayments;
import com.example.card_plugin.support.WireMockServers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Istovremeni callback-ovi za isto plaćanje (banka ponavlja, dve instance plugina) nad pravim
 * PostgreSQL-om i sa pravim pozadinskim javljanjem: status se upiše jednom i Core ga dobije
 * tačno jednom. Bez Dockera se preskače.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.jpa.hibernate.ddl-auto=create")
@Testcontainers(disabledWithoutDocker = true)
class BankCallbackPostgresTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @DynamicPropertySource
    static void externalSystems(DynamicPropertyRegistry registry) {
        registry.add("card.bank.base-url", WireMockServers.BANK::baseUrl);
        registry.add("card.core.base-url", WireMockServers.CORE::baseUrl);
    }

    @LocalServerPort
    private int port;
    @Autowired
    private CardPaymentRepository repository;
    @Autowired
    private StanGenerator stanGenerator;

    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void reset() {
        WireMockServers.BANK.resetAll();
        WireMockServers.CORE.resetAll();
    }

    @Test
    void paralelniCallbackoviJavljajuCoreuTacnoJednom() throws Exception {
        Instant ts = Instant.now().truncatedTo(ChronoUnit.MICROS);
        UUID paymentId = UUID.randomUUID();
        CardPayment p = repository.save(TestPayments.payment(stanGenerator.next(), ts)
                .paymentId(paymentId).paymentUrl("http://localhost:4201/pay/" + paymentId)
                .expiresAt(ts.plusSeconds(900)).status(CardPaymentStatus.PENDING).build());

        WireMockServers.BANK.stubFor(get(urlPathEqualTo("/bank/api/transactions")).willReturn(aResponse()
                .withStatus(200).withHeader("Content-Type", "application/json").withFixedDelay(50)
                .withBody("""
                        {"paymentId":"%s","merchantId":"%s","stan":"%s","pspTimestamp":"%s","amount":250.00,
                         "currency":"RSD","status":"RESERVED","globalTransactionId":"%s",
                         "acquirerTimestamp":"2026-12-02T10:05:00Z"}
                        """.formatted(paymentId, p.getAcquirerMerchantId(), p.getStan(), ts, UUID.randomUUID()))));
        WireMockServers.CORE.stubFor(post(urlPathMatching("/api/internal/transactions/.+/status"))
                .willReturn(aResponse().withStatus(200)));

        String body = """
                {"merchantId":"%s","stan":"%s","pspTimestamp":"%s","paymentId":"%s","status":"RESERVED"}
                """.formatted(p.getAcquirerMerchantId(), p.getStan(), ts, paymentId);
        int threads = 8;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<Integer>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/card/callbacks/bank"))
                                    .header("Content-Type", "application/json")
                                    .POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                            HttpResponse.BodyHandlers.discarding()).statusCode();
                }));
            }
            start.countDown();
            for (Future<Integer> f : futures) {
                assertThat(f.get()).isEqualTo(200);
            }
        } finally {
            pool.shutdownNow();
        }

        // javljanje ide u pozadini: čeka se da Core odgovor bude zabeležen, pa još malo za eventualni duplikat
        long deadline = System.currentTimeMillis() + 5_000;
        while (repository.findById(p.getId()).orElseThrow().getCoreNotifiedAt() == null
                && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
        Thread.sleep(300);

        CardPayment stored = repository.findById(p.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(CardPaymentStatus.SUCCESS);
        assertThat(stored.getCoreNotifiedAt()).isNotNull();
        WireMockServers.CORE.verify(1, postRequestedFor(
                urlPathEqualTo("/api/internal/transactions/" + p.getPspTransactionId() + "/status")));
    }

    /**
     * Callback i povratak kupca stižu istovremeno. Status se upiše jednom; Core ga može dobiti
     * više puta (povratak šalje jedan pokušaj ako pozadinsko javljanje još traje), ali uvek isti.
     */
    @Test
    void callbackIPovratakKupcaIstovremeno() throws Exception {
        Instant ts = Instant.now().truncatedTo(ChronoUnit.MICROS);
        UUID paymentId = UUID.randomUUID();
        CardPayment p = repository.save(TestPayments.payment(stanGenerator.next(), ts)
                .paymentId(paymentId).paymentUrl("http://localhost:4201/pay/" + paymentId)
                .expiresAt(ts.plusSeconds(900)).status(CardPaymentStatus.PENDING).build());
        WireMockServers.BANK.stubFor(get(urlPathEqualTo("/bank/api/transactions")).willReturn(aResponse()
                .withStatus(200).withHeader("Content-Type", "application/json").withFixedDelay(50)
                .withBody("""
                        {"paymentId":"%s","merchantId":"%s","stan":"%s","pspTimestamp":"%s","amount":250.00,
                         "currency":"RSD","status":"DECLINED","globalTransactionId":"%s",
                         "acquirerTimestamp":"2026-12-02T10:05:00Z"}
                        """.formatted(paymentId, p.getAcquirerMerchantId(), p.getStan(), ts, UUID.randomUUID()))));
        WireMockServers.CORE.stubFor(post(urlPathMatching("/api/internal/transactions/.+/status"))
                .willReturn(aResponse().withStatus(200)));

        String callbackBody = """
                {"merchantId":"%s","stan":"%s","pspTimestamp":"%s","paymentId":"%s","status":"DECLINED"}
                """.formatted(p.getAcquirerMerchantId(), p.getStan(), ts, paymentId);
        HttpClient noRedirect = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Future<Integer>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < 4; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/card/callbacks/bank"))
                                    .header("Content-Type", "application/json")
                                    .POST(HttpRequest.BodyPublishers.ofString(callbackBody)).build(),
                            HttpResponse.BodyHandlers.discarding()).statusCode();
                }));
                futures.add(pool.submit(() -> {
                    start.await();
                    return noRedirect.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port
                                    + "/card/return?paymentId=" + paymentId + "&status=RESERVED")).GET().build(),
                            HttpResponse.BodyHandlers.discarding()).statusCode();
                }));
            }
            start.countDown();
            for (Future<Integer> f : futures) {
                assertThat(f.get()).isIn(200, 302);
            }
        } finally {
            pool.shutdownNow();
        }

        long deadline = System.currentTimeMillis() + 5_000;
        while (repository.findById(p.getId()).orElseThrow().getCoreNotifiedAt() == null
                && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
        Thread.sleep(300);

        CardPayment stored = repository.findById(p.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(CardPaymentStatus.FAILED);
        assertThat(stored.getCoreNotifiedAt()).isNotNull();
        var coreCalls = WireMockServers.CORE.findAll(postRequestedFor(
                urlPathEqualTo("/api/internal/transactions/" + p.getPspTransactionId() + "/status")));
        assertThat(coreCalls).isNotEmpty()
                .allSatisfy(r -> assertThat(r.getBodyAsString()).contains("\"status\":\"FAILED\""));
    }
}
