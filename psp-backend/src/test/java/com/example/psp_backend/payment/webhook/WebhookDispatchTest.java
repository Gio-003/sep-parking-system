package com.example.psp_backend.payment.webhook;

import com.example.psp_backend.model.Client;
import com.example.psp_backend.payment.support.PaymentFixture;
import com.example.psp_backend.payment.support.PluginWireMock;
import com.example.psp_backend.payment.transaction.PluginStatusReport;
import com.example.psp_backend.payment.transaction.PspTransaction;
import com.example.psp_backend.payment.transaction.TransactionExpiryJob;
import com.example.psp_backend.payment.transaction.TransactionStatus;
import com.example.psp_backend.payment.transaction.TransactionTransitions;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static com.example.psp_backend.payment.support.PaymentFixture.PAYMENT_ID;
import static com.example.psp_backend.payment.support.PluginWireMock.SERVER;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** Webhook outbox i dispečer; WireMock glumi parking (putanje /hook-*). */
@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
class WebhookDispatchTest {

    private static final String SECRET = "whsec_test-tajna-za-potpis-0123456789abcdef";
    private static final String GTX = "9d2e5f1a-0c1b-4a7e-8f3d-2b1c0a9e8d7f";

    @DynamicPropertySource
    static void plugin(DynamicPropertyRegistry registry) {
        PluginWireMock.register(registry);
    }

    @Autowired
    private PaymentFixture fixture;
    @Autowired
    private TransactionTransitions transitions;
    @Autowired
    private TransactionExpiryJob expiryJob;
    @Autowired
    private WebhookDispatcher dispatcher;
    @Autowired
    private WebhookDeliveryRepository deliveries;
    @Autowired
    private ClientWebhookRepository webhooks;
    @Autowired
    private WebhookSecretCipher cipher;

    private Client parking;

    @BeforeEach
    void setUp() {
        SERVER.resetAll();
        parking = fixture.parking();
        configureWebhook(parking, "/hook-a");
    }

    @AfterEach
    void tearDown() throws InterruptedException {
        assertThat(dispatcher.awaitIdle(15_000)).isTrue();
        fixture.cleanUp();
    }

    private void configureWebhook(Client c, String path) {
        webhooks.save(ClientWebhook.builder().client(c).url(SERVER.baseUrl() + path)
                .secretEnc(cipher.encrypt(SECRET, c.getId())).createdAt(Instant.now()).build());
    }

    private static void stubParking(String path, int status) {
        SERVER.stubFor(post(urlEqualTo(path)).willReturn(aResponse().withStatus(status)));
    }

    private PspTransaction finished(Client c, String orderId, TransactionStatus status) {
        PspTransaction t = fixture.redirected(c, orderId);
        transitions.applyPluginStatus(t.getPspTransactionId(), "CARD", new PluginStatusReport(status, PAYMENT_ID,
                null, null, status == TransactionStatus.EXPIRED ? null : GTX,
                status == TransactionStatus.EXPIRED ? null : Instant.parse("2026-12-06T10:01:05.123456Z")), "CARD");
        return t;
    }

    private WebhookDelivery delivery(PspTransaction t) {
        List<WebhookDelivery> list = deliveries.findByTransactionId(t.getId());
        assertThat(list).hasSize(1);
        return list.get(0);
    }

    private void dispatchAndWait() throws InterruptedException {
        dispatcher.dispatch();
        assertThat(dispatcher.awaitIdle(10_000)).isTrue();
    }

    private static String hmac(String secret, String t, byte[] body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        mac.update((t + ".").getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(mac.doFinal(body));
    }

    @Test
    void uspehSeIsporucujeSaPotpisomPoUgovoru() throws Exception {
        stubParking("/hook-a", 200);
        PspTransaction t = finished(parking, "ORD-1", TransactionStatus.SUCCESS);

        dispatchAndWait();

        List<LoggedRequest> requests = SERVER.findAll(postRequestedFor(urlEqualTo("/hook-a")));
        assertThat(requests).hasSize(1);
        LoggedRequest r = requests.get(0);
        String body = r.getBodyAsString();
        assertThat((String) JsonPath.read(body, "$.eventType")).isEqualTo("transaction.status");
        assertThat((String) JsonPath.read(body, "$.pspTransactionId")).isEqualTo(t.getPspTransactionId().toString());
        assertThat((String) JsonPath.read(body, "$.merchantOrderId")).isEqualTo("ORD-1");
        assertThat((String) JsonPath.read(body, "$.status")).isEqualTo("SUCCESS");
        assertThat(body).contains("\"amount\":250.00");
        assertThat((String) JsonPath.read(body, "$.currency")).isEqualTo("RSD");
        assertThat((String) JsonPath.read(body, "$.paymentMethod")).isEqualTo("CARD");
        assertThat((String) JsonPath.read(body, "$.globalTransactionId")).isEqualTo(GTX);
        assertThat((String) JsonPath.read(body, "$.acquirerTimestamp")).isEqualTo("2026-12-06T10:01:05.123456Z");
        assertThat((String) JsonPath.read(body, "$.eventId")).isEqualTo(r.getHeader("X-PSP-Event-Id"));

        String[] sig = r.getHeader("X-PSP-Signature").split(",");
        assertThat(sig[0]).startsWith("t=");
        assertThat(sig[1]).startsWith("v1=").hasSize(3 + 64);
        String ts = sig[0].substring(2);
        assertThat(Long.parseLong(ts)).isCloseTo(Instant.now().getEpochSecond(), within(10L));
        assertThat(sig[1].substring(3)).isEqualTo(hmac(SECRET, ts, r.getBody()));

        WebhookDelivery d = delivery(t);
        assertThat(d.getStatus()).isEqualTo(WebhookDeliveryStatus.DELIVERED);
        assertThat(d.getAttempts()).isEqualTo(1);
        assertThat(d.getDeliveredAt()).isNotNull();
        assertThat(d.getLockedBy()).isNull();
    }

    @Test
    void svakiZavrsniStatusDobijaWebhook() throws Exception {
        stubParking("/hook-a", 200);
        PspTransaction success = finished(parking, "ORD-S", TransactionStatus.SUCCESS);
        PspTransaction failed = finished(parking, "ORD-F", TransactionStatus.FAILED);
        PspTransaction error = finished(parking, "ORD-E", TransactionStatus.ERROR);
        PspTransaction expiredByPlugin = finished(parking, "ORD-P", TransactionStatus.EXPIRED);
        // istek pre izbora metode (Core) i odbijen init (plugin 4xx)
        PspTransaction expired = fixture.transaction(parking, "ORD-X");
        fixture.expire(expired);
        expiryJob.run();
        PspTransaction initError = fixture.reload(fixture.transaction(parking, "ORD-I"));
        initError.setPaymentMethod("CARD");
        fixture.save(initError);
        transitions.markInitError(initError.getId(), "CARD", "init odbijen (422)", Instant.now());

        dispatchAndWait();

        assertThat(SERVER.findAll(postRequestedFor(urlEqualTo("/hook-a")))).hasSize(6);
        for (Object[] c : new Object[][]{{success, "SUCCESS"}, {failed, "FAILED"}, {error, "ERROR"},
                {expiredByPlugin, "EXPIRED"}, {expired, "EXPIRED"}, {initError, "ERROR"}}) {
            WebhookDelivery d = delivery((PspTransaction) c[0]);
            assertThat(d.getStatus()).isEqualTo(WebhookDeliveryStatus.DELIVERED);
            assertThat((String) JsonPath.read(d.getPayload(), "$.status")).isEqualTo(c[1]);
        }
        String expiredBody = delivery(expired).getPayload();
        assertThat((Object) JsonPath.read(expiredBody, "$.paymentMethod")).isNull();
        assertThat((Object) JsonPath.read(expiredBody, "$.globalTransactionId")).isNull();
        assertThat((Object) JsonPath.read(expiredBody, "$.acquirerTimestamp")).isNull();
    }

    @Test
    void ponovljenoJavljanjeIstogStatusaNePraviDrugiWebhook() {
        PspTransaction t = finished(parking, "ORD-1", TransactionStatus.SUCCESS);
        transitions.applyPluginStatus(t.getPspTransactionId(), "CARD", new PluginStatusReport(TransactionStatus.SUCCESS,
                PAYMENT_ID, null, null, GTX, Instant.now()), "CARD");
        transitions.applyPluginStatus(t.getPspTransactionId(), "CARD", new PluginStatusReport(TransactionStatus.FAILED,
                PAYMENT_ID, null, null, GTX, Instant.now()), "CARD");
        assertThat(deliveries.findByTransactionId(t.getId())).hasSize(1);
    }

    @Test
    void neuspehSePonavljaPoRasporeduSaIstimTelomIEventId() throws Exception {
        stubParking("/hook-a", 500);
        PspTransaction t = finished(parking, "ORD-1", TransactionStatus.SUCCESS);

        Instant before = Instant.now();
        dispatchAndWait();
        WebhookDelivery d = delivery(t);
        assertThat(d.getStatus()).isEqualTo(WebhookDeliveryStatus.PENDING);
        assertThat(d.getAttempts()).isEqualTo(1);
        assertThat(d.getLastResult()).isEqualTo("HTTP 500");
        assertThat(Duration.between(before, d.getNextAttemptAt()).toSeconds()).isBetween(29L, 31L);
        assertThat(d.getLockedBy()).isNull();

        // pre roka se ne šalje ponovo
        dispatchAndWait();
        assertThat(SERVER.findAll(postRequestedFor(urlEqualTo("/hook-a")))).hasSize(1);

        d.setNextAttemptAt(Instant.now().minusSeconds(1));
        deliveries.save(d);
        dispatchAndWait();
        d = delivery(t);
        assertThat(d.getAttempts()).isEqualTo(2);
        assertThat(Duration.between(Instant.now(), d.getNextAttemptAt()).toSeconds()).isBetween(55L, 61L);

        SERVER.resetAll();
        stubParking("/hook-a", 204);
        d.setNextAttemptAt(Instant.now().minusSeconds(1));
        deliveries.save(d);
        dispatchAndWait();
        assertThat(delivery(t).getStatus()).isEqualTo(WebhookDeliveryStatus.DELIVERED);
        assertThat(delivery(t).getAttempts()).isEqualTo(3);
        LoggedRequest last = SERVER.findAll(postRequestedFor(urlEqualTo("/hook-a"))).get(0);
        assertThat(last.getBodyAsString()).isEqualTo(d.getPayload());
        assertThat(last.getHeader("X-PSP-Event-Id")).isEqualTo(d.getEventId().toString());
    }

    @Test
    void posleSvihPokusajaIsporukaJeFailedSaUpozorenjem(CapturedOutput output) throws Exception {
        stubParking("/hook-a", 503);
        PspTransaction t = finished(parking, "ORD-1", TransactionStatus.SUCCESS);
        WebhookDelivery d = delivery(t);
        d.setAttempts(10);
        deliveries.save(d);

        dispatchAndWait();

        d = delivery(t);
        assertThat(d.getStatus()).isEqualTo(WebhookDeliveryStatus.FAILED);
        assertThat(d.getAttempts()).isEqualTo(11);
        assertThat(output.getAll()).contains("Webhook " + d.getEventId() + " (transakcija id=" + t.getId())
                .contains("posle 11 poku").contains("poslednji: HTTP 503")
                .contains("GET /api/v1/transactions");

        d.setNextAttemptAt(Instant.now().minusSeconds(1));
        deliveries.save(d);
        dispatchAndWait();
        assertThat(SERVER.findAll(postRequestedFor(urlEqualTo("/hook-a")))).hasSize(1);
    }

    @Test
    void bezPodesenogWebhookaPokusajNeuspevaBezSlanja() throws Exception {
        webhooks.deleteAll();
        PspTransaction t = finished(parking, "ORD-1", TransactionStatus.SUCCESS);

        dispatchAndWait();

        assertThat(delivery(t).getLastResult()).isEqualTo("webhook nije podešen");
        assertThat(delivery(t).getStatus()).isEqualTo(WebhookDeliveryStatus.PENDING);
        assertThat(SERVER.getAllServeEvents()).isEmpty();
    }

    @Test
    void sporKlijentNeUsporavaOstale() throws Exception {
        Client slow = fixture.merchant("MRC-spor", true, "{\"acquirerMerchantId\":\"B-1\"}");
        configureWebhook(slow, "/hook-spor");
        SERVER.stubFor(post(urlEqualTo("/hook-spor")).willReturn(aResponse().withStatus(200).withFixedDelay(10_000)));
        stubParking("/hook-a", 200);
        // spori klijent ima više dospelih isporuka i one su prve u redu
        List<PspTransaction> slowTx = List.of(finished(slow, "S-1", TransactionStatus.SUCCESS),
                finished(slow, "S-2", TransactionStatus.SUCCESS), finished(slow, "S-3", TransactionStatus.SUCCESS));
        PspTransaction fast = finished(parking, "ORD-1", TransactionStatus.SUCCESS);

        long start = System.nanoTime();
        int claimed = dispatcher.dispatch();
        assertThat(claimed).isEqualTo(3);   // 2 sporog (limit po klijentu) + 1 brzog

        while (SERVER.findAll(postRequestedFor(urlEqualTo("/hook-a"))).isEmpty()
                && System.nanoTime() - start < Duration.ofSeconds(4).toNanos()) {
            Thread.sleep(20);
        }
        long fastMs = Duration.ofNanos(System.nanoTime() - start).toMillis();
        assertThat(SERVER.findAll(postRequestedFor(urlEqualTo("/hook-a")))).hasSize(1);
        assertThat(fastMs).isLessThan(1500);

        // dok spori drže svoje niti, novi takt ne preuzima više od limita sporog klijenta
        assertThat(dispatcher.dispatch()).isZero();

        assertThat(delivery(fast).getStatus()).isEqualTo(WebhookDeliveryStatus.DELIVERED);

        // sporom klijentu svaki pokušaj ističe posle 5 s; treća isporuka kreće čim se oslobodi
        // njegovo mesto (2 talasa), a ne tek na sledećem taktu
        assertThat(dispatcher.awaitIdle(15_000)).isTrue();
        assertThat(slowTx).allSatisfy(t -> {
            assertThat(delivery(t).getAttempts()).isEqualTo(1);
            assertThat(delivery(t).getLastResult()).isEqualTo("timeout");
        });
        assertThat(Duration.ofNanos(System.nanoTime() - start).toMillis()).isBetween(9_000L, 13_000L);
    }

    @Test
    void zakupljenaIsporukaSeNePreuzimaPonovo() {
        PspTransaction t = finished(parking, "ORD-1", TransactionStatus.SUCCESS);
        WebhookDelivery d = delivery(t);
        d.setLockedBy("druga-instanca");
        d.setLockedUntil(Instant.now().plusSeconds(60));
        deliveries.save(d);

        assertThat(dispatcher.dispatch()).isZero();

        d.setLockedUntil(Instant.now().minusSeconds(1));   // zakup istekao (instanca pala)
        deliveries.save(d);
        stubParking("/hook-a", 200);
        assertThat(dispatcher.dispatch()).isEqualTo(1);
    }

    @Test
    void ishodSeNeUpisujeAkoJeZakupIzgubljen() {
        PspTransaction t = finished(parking, "ORD-1", TransactionStatus.SUCCESS);
        WebhookDeliveryStore.Claimed c = new WebhookDeliveryStore.Claimed(delivery(t).getId(), parking.getId(),
                UUID.randomUUID(), "{}", 0);
        WebhookDelivery d = delivery(t);
        d.setLockedBy("druga-instanca");
        deliveries.save(d);

        dispatcherStore().recordSuccess(c, dispatcher.instanceId(), Instant.now());

        assertThat(delivery(t).getStatus()).isEqualTo(WebhookDeliveryStatus.PENDING);
    }

    @Autowired
    private WebhookDeliveryStore store;

    private WebhookDeliveryStore dispatcherStore() {
        return store;
    }
}
