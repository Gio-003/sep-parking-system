package com.example.acquirer_bank.payment;

import com.example.acquirer_bank.common.crypto.CvvCalculator;
import com.example.acquirer_bank.common.crypto.PanHasher;
import com.example.acquirer_bank.model.BankTransaction;
import com.example.acquirer_bank.model.BankTransactionStatus;
import com.example.acquirer_bank.model.PaymentRequest;
import com.example.acquirer_bank.repository.AccountRepository;
import com.example.acquirer_bank.repository.BankTransactionRepository;
import com.example.acquirer_bank.repository.CardRepository;
import com.example.acquirer_bank.repository.PaymentRequestRepository;
import com.example.acquirer_bank.service.PspCallbackClient;
import com.example.acquirer_bank.support.TestCards;
import com.example.acquirer_bank.support.TestCards.TestCard;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Dva paralelna refund zahteva nad PostgreSQL-om: rezervacija se smanjuje tačno jednom.
 * Bez Dockera se test preskače.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.jpa.hibernate.ddl-auto=create")
@Testcontainers(disabledWithoutDocker = true)
class RefundPostgresTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    private static final String MERCHANT_ID = "BANK-MRC-PARKING-01";
    private static final AtomicLong NEXT_STAN = new AtomicLong(800_000);

    @LocalServerPort int port;
    @Autowired AccountRepository accountRepository;
    @Autowired CardRepository cardRepository;
    @Autowired PaymentRequestRepository paymentRequestRepository;
    @Autowired BankTransactionRepository bankTransactionRepository;
    @Autowired PanHasher panHasher;
    @Autowired CvvCalculator cvvCalculator;

    @MockitoBean PspCallbackClient callbackClient;

    private final HttpClient http = HttpClient.newHttpClient();

    private record Response(int status, String body) {
        String json(String path) {
            return JsonPath.read(body, path);
        }
    }

    @Test
    void twoParallelRefundsReleaseReservationOnce() throws Exception {
        TestCard card = TestCards.newCard(accountRepository, cardRepository, panHasher, "10000.00");
        UUID paymentId = createPayment("400.00");
        assertThat(pay(paymentId, card).json("$.status")).isEqualTo("RESERVED");
        BankTransaction reservedTx = tx(paymentId);
        assertThat(reserved(card)).isEqualByComparingTo("400.00");

        String body = "{\"globalTransactionId\":\"" + reservedTx.getGlobalTransactionId() + "\"}";
        List<Response> responses = runConcurrently(List.of(
                () -> send("POST", "/bank/api/refunds", body),
                () -> send("POST", "/bank/api/refunds", body)));

        assertThat(responses).extracting(Response::status).containsOnly(200);
        assertThat(responses).extracting(r -> r.json("$.status")).containsOnly("REFUNDED");
        assertThat(tx(paymentId).getStatus()).isEqualTo(BankTransactionStatus.REFUNDED);
        assertThat(reserved(card)).isEqualByComparingTo(BigDecimal.ZERO);
    }

    private Response send(String method, String path, String json) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json");
        b = json == null ? b.GET() : b.method(method, HttpRequest.BodyPublishers.ofString(json));
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        return new Response(r.statusCode(), r.body());
    }

    private UUID createPayment(String amount) throws Exception {
        Response r = send("POST", "/bank/api/payment-requests", """
                {"merchantId":"%s","amount":%s,"currency":"RSD","stan":"%d","pspTimestamp":"%s"}
                """.formatted(MERCHANT_ID, amount, NEXT_STAN.incrementAndGet(), Instant.now()));
        assertThat(r.status()).isEqualTo(201);
        return UUID.fromString(r.json("$.paymentId"));
    }

    private Response pay(UUID paymentId, TestCard card) throws Exception {
        return send("POST", "/bank/pay/" + paymentId, """
                {"pan":"%s","securityCode":"%s","cardHolderName":"Test Kupac","expiry":"%s"}
                """.formatted(card.pan(), cvvCalculator.compute(card.pan(), card.expiryMonth(), card.expiryYear()),
                card.expiry()));
    }

    private BigDecimal reserved(TestCard card) {
        return accountRepository.findById(card.account().getId()).orElseThrow().getReservedAmount();
    }

    private BankTransaction tx(UUID paymentId) {
        PaymentRequest pr = paymentRequestRepository.findByPaymentId(paymentId).orElseThrow();
        return bankTransactionRepository.findByPaymentRequestId(pr.getId()).orElseThrow();
    }

    private static <T> List<T> runConcurrently(List<Callable<T>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> f : futures) {
                results.add(f.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
