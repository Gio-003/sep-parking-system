package com.example.card_plugin.controller;

import com.example.card_plugin.repository.CardPaymentRepository;
import com.example.card_plugin.security.InternalTokenFilter;
import com.example.card_plugin.support.TestPayments;
import com.example.card_plugin.support.WireMockServers;
import com.jayway.jsonpath.JsonPath;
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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Istovremeni init-i sa istim pspTransactionId preko pravog HTTP-a nad pravim PostgreSQL-om:
 * nastaje tačno jedan red, a svi pozivaoci dobijaju istu formu. Bez Dockera se preskače.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.jpa.hibernate.ddl-auto=create")
@Testcontainers(disabledWithoutDocker = true)
class PaymentInitPostgresTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    private static final String TOKEN = "test-internal-token-0123456789abcdef0123";

    @DynamicPropertySource
    static void bank(DynamicPropertyRegistry registry) {
        registry.add("card.bank.base-url", WireMockServers.BANK::baseUrl);
    }

    @LocalServerPort
    private int port;

    @Autowired
    private CardPaymentRepository repository;

    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void resetBank() {
        WireMockServers.BANK.resetAll();
    }

    @Test
    void paralelniInitiSaIstimIdemNapraveJedanRedIIstuFormu() throws Exception {
        UUID pspTransactionId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        // banka je idempotentna: isti STAN + pspTimestamp uvek vraća istu formu
        WireMockServers.BANK.stubFor(post(urlPathEqualTo("/bank/api/payment-requests")).willReturn(aResponse()
                .withStatus(201).withHeader("Content-Type", "application/json").withFixedDelay(100)
                .withBody("""
                        {"paymentId":"%s","paymentUrl":"http://localhost:4201/pay/%s","expiresAt":"2030-01-01T00:00:00Z"}
                        """.formatted(paymentId, paymentId))));
        String body = """
                {"pspTransactionId":"%s","pspMerchantId":"%s","amount":250.00,"currency":"RSD",
                 "config":{"acquirerMerchantId":"%s"}}
                """.formatted(pspTransactionId, TestPayments.PSP_MERCHANT_ID, TestPayments.ACQUIRER_MERCHANT_ID);

        int threads = 10;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<HttpResponse<String>> responses = new ArrayList<>();
        try {
            List<Callable<HttpResponse<String>>> calls = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                calls.add(() -> {
                    start.await();
                    return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/card/api/payments"))
                            .header("Content-Type", "application/json")
                            .header(InternalTokenFilter.HEADER, TOKEN)
                            .POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                            HttpResponse.BodyHandlers.ofString());
                });
            }
            List<Future<HttpResponse<String>>> futures = new ArrayList<>();
            for (Callable<HttpResponse<String>> call : calls) {
                futures.add(pool.submit(call));
            }
            start.countDown();
            for (Future<HttpResponse<String>> f : futures) {
                responses.add(f.get());
            }
        } finally {
            pool.shutdownNow();
        }

        long created = responses.stream().filter(r -> r.statusCode() == 201).count();
        assertThat(responses).allSatisfy(r -> assertThat(r.statusCode()).isIn(200, 201));
        assertThat(created).isEqualTo(1);
        Set<String> paymentIds = new HashSet<>();
        Set<String> stans = new HashSet<>();
        for (HttpResponse<String> r : responses) {
            paymentIds.add(JsonPath.read(r.body(), "$.paymentId"));
            stans.add(JsonPath.read(r.body(), "$.stan"));
        }
        assertThat(paymentIds).containsExactly(paymentId.toString());
        assertThat(stans).hasSize(1);
        assertThat(repository.findAll()).filteredOn(p -> p.getPspTransactionId().equals(pspTransactionId)).hasSize(1);
    }
}
