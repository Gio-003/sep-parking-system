package com.example.acquirer_bank.payment;

import com.example.acquirer_bank.common.crypto.CvvCalculator;
import com.example.acquirer_bank.common.crypto.PanHasher;
import com.example.acquirer_bank.model.BankTransaction;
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
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Plaćanje preko pravog HTTP-a nad pravim PostgreSQL-om (Testcontainers): istovremeni POST-ovi
 * na istu formu, rezervacija i nedovoljna sredstva. Ovde H2 nije dovoljan, jer se proverava
 * kako baza zaključava redove kod atomskih UPDATE-a.
 * <p>
 * Bez Dockera se test preskače (ne pada). ddl-auto=create: vidi AccountReservationTest.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.jpa.hibernate.ddl-auto=create")
@Testcontainers(disabledWithoutDocker = true)
class CardPaymentPostgresTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    private static final String MERCHANT_ID = "BANK-MRC-PARKING-01";
    private static final AtomicLong NEXT_STAN = new AtomicLong(500_000);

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

    private TestCard newCard(String balance) {
        return TestCards.newCard(accountRepository, cardRepository, panHasher, balance);
    }

    private BigDecimal reserved(TestCard card) {
        return accountRepository.findById(card.account().getId()).orElseThrow().getReservedAmount();
    }

    private List<BankTransaction> transactionsOf(UUID paymentId) {
        PaymentRequest pr = paymentRequestRepository.findByPaymentId(paymentId).orElseThrow();
        return bankTransactionRepository.findByPaymentRequestId(pr.getId()).stream().toList();
    }

    /** Pokreće sve zadatke istovremeno (zajednički start) i vraća njihove rezultate. */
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

    @Test
    void twoParallelPostsOnSameFormChargeExactlyOnce() throws Exception {
        TestCard card = newCard("10000.00");
        UUID paymentId = createPayment("700.00");

        List<Response> responses = runConcurrently(List.of(() -> pay(paymentId, card), () -> pay(paymentId, card)));

        assertThat(responses).extracting(Response::status).containsExactlyInAnyOrder(200, 410);
        Response ok = responses.stream().filter(r -> r.status() == 200).findFirst().orElseThrow();
        assertThat(ok.json("$.status")).isEqualTo("RESERVED");
        Response gone = responses.stream().filter(r -> r.status() == 410).findFirst().orElseThrow();
        assertThat(gone.json("$.message")).isEqualTo("Plaćanje je već pokušano");

        assertThat(transactionsOf(paymentId)).hasSize(1);
        assertThat(reserved(card)).isEqualByComparingTo("700.00");
        verify(callbackClient, times(1)).send(any());
    }

    @Test
    void manyParallelPostsOnSameFormStillChargeExactlyOnce() throws Exception {
        TestCard card = newCard("10000.00");
        UUID paymentId = createPayment("100.00");
        List<Callable<Response>> tasks = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            tasks.add(() -> pay(paymentId, card));
        }

        List<Response> responses = runConcurrently(tasks);

        assertThat(responses).filteredOn(r -> r.status() == 200).hasSize(1);
        assertThat(responses).filteredOn(r -> r.status() == 410).hasSize(9);
        assertThat(reserved(card)).isEqualByComparingTo("100.00");
    }

    @Test
    void insufficientFundsIsDeclinedAndNothingIsReserved() throws Exception {
        TestCard card = newCard("100.00");
        UUID tooMuch = createPayment("100.01");

        Response r = pay(tooMuch, card);

        assertThat(r.status()).isEqualTo(200);
        assertThat(r.json("$.status")).isEqualTo("DECLINED");
        assertThat(transactionsOf(tooMuch)).singleElement()
                .satisfies(tx -> assertThat(tx.getDeclineReason()).isEqualTo("INSUFFICIENT_FUNDS"));
        assertThat(reserved(card)).isEqualByComparingTo("0");
    }

    @Test
    void exactAvailableBalanceIsReserved() throws Exception {
        TestCard card = newCard("100.00");

        assertThat(pay(createPayment("100.00"), card).json("$.status")).isEqualTo("RESERVED");
        assertThat(reserved(card)).isEqualByComparingTo("100.00");
        // sada je raspoloživo 0
        assertThat(pay(createPayment("0.01"), card).json("$.status")).isEqualTo("DECLINED");
    }

    @Test
    void parallelPaymentsFromSameAccountNeverOverdraw() throws Exception {
        // 100 RSD na računu, 5 različitih formi po 30 RSD istovremeno: tačno 3 smeju da prođu
        TestCard card = newCard("100.00");
        List<Callable<Response>> tasks = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            UUID paymentId = createPayment("30.00");
            tasks.add(() -> pay(paymentId, card));
        }

        List<Response> responses = runConcurrently(tasks);

        assertThat(responses).extracting(Response::status).containsOnly(200);
        assertThat(responses).extracting(r -> r.json("$.status"))
                .containsExactlyInAnyOrder("RESERVED", "RESERVED", "RESERVED", "DECLINED", "DECLINED");
        assertThat(reserved(card)).isEqualByComparingTo("90.00");
    }
}
