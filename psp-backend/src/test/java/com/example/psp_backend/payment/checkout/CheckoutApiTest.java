package com.example.psp_backend.payment.checkout;

import com.example.psp_backend.model.Client;
import com.example.psp_backend.payment.support.PaymentFixture;
import com.example.psp_backend.payment.support.PluginWireMock;
import com.example.psp_backend.payment.transaction.EventSource;
import com.example.psp_backend.payment.transaction.PspTransaction;
import com.example.psp_backend.payment.transaction.TransactionEvent;
import com.example.psp_backend.payment.transaction.TransactionEventRepository;
import com.example.psp_backend.payment.transaction.TransactionExpiryJob;
import com.example.psp_backend.payment.transaction.TransactionStatus;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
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

import java.util.List;
import java.util.UUID;

import static com.example.psp_backend.payment.support.PaymentFixture.ACQUIRER_MERCHANT_ID;
import static com.example.psp_backend.payment.support.PaymentFixture.FORM_URL;
import static com.example.psp_backend.payment.support.PaymentFixture.PAYMENT_ID;
import static com.example.psp_backend.payment.support.PaymentFixture.pluginBody;
import static com.example.psp_backend.payment.support.PaymentFixture.stubPluginOk;
import static com.example.psp_backend.payment.support.PluginWireMock.SERVER;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class CheckoutApiTest {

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
    @Autowired
    private TransactionExpiryJob expiryJob;

    private Client parking;
    private PspTransaction tx;

    @BeforeEach
    void setUp() {
        SERVER.resetAll();
        parking = fixture.parking();
        tx = fixture.transaction(parking, "ORD-1");
    }

    @AfterEach
    void tearDown() {
        fixture.cleanUp();
    }

    private ResultActions view(UUID id) throws Exception {
        return mvc.perform(get("/checkout/api/{id}", id));
    }

    private ResultActions choose(UUID id, String code) throws Exception {
        return mvc.perform(post("/checkout/api/{id}/methods/{code}", id, code));
    }

    private List<TransactionEvent> events(PspTransaction t) {
        return events.findByTransactionIdOrderByIdAsc(t.getId());
    }

    // ---- GET ----

    @Test
    void prikazTransakcijeSaPonudjenimMetodama() throws Exception {
        String body = view(tx.getPspTransactionId())
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.pspTransactionId").value(tx.getPspTransactionId().toString()))
                .andExpect(jsonPath("$.merchantName").value("Prodavac MRC-parking"))
                .andExpect(jsonPath("$.status").value("INITIATED"))
                .andExpect(jsonPath("$.currency").value("RSD"))
                .andExpect(jsonPath("$.paymentMethod").value(nullValue()))
                .andExpect(jsonPath("$.paymentUrl").value(nullValue()))
                .andExpect(jsonPath("$.methods", hasSize(1)))
                .andExpect(jsonPath("$.methods[0].code").value("CARD"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).contains("\"amount\":250.00").doesNotContain("merchantId").doesNotContain("ORD-1");
    }

    @Test
    void cardSeNeNudiBezPodesavanjaIliKadNijeAktivan() throws Exception {
        PspTransaction noConfig = fixture.transaction(fixture.merchant("MRC-bez-config", true, null), "ORD-1");
        PspTransaction inactive = fixture.transaction(
                fixture.merchant("MRC-neaktivan", false, "{\"acquirerMerchantId\":\"B-1\"}"), "ORD-1");
        PspTransaction broken = fixture.transaction(fixture.merchant("MRC-los-json", true, "{nije json"), "ORD-1");

        for (PspTransaction t : List.of(noConfig, inactive, broken)) {
            view(t.getPspTransactionId()).andExpect(status().isOk()).andExpect(jsonPath("$.methods", hasSize(0)));
            choose(t.getPspTransactionId(), "CARD")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Način plaćanja nije dostupan"));
        }
        assertThat(SERVER.getAllServeEvents()).isEmpty();
    }

    @Test
    void nepoznataIliNeispravnaTransakcija() throws Exception {
        view(UUID.randomUUID()).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Plaćanje ne postoji"));
        choose(UUID.randomUUID(), "CARD").andExpect(status().isNotFound());
        mvc.perform(get("/checkout/api/nije-uuid")).andExpect(status().isBadRequest());
    }

    // ---- POST: izbor metode ----

    @Test
    void izborKarticePozivaPluginIPreusmerava() throws Exception {
        stubPluginOk(tx.getPspTransactionId());

        choose(tx.getPspTransactionId(), "card")
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.paymentMethod").value("CARD"))
                .andExpect(jsonPath("$.paymentUrl").value(FORM_URL));

        SERVER.verify(1, postRequestedFor(urlEqualTo("/card/api/payments"))
                .withHeader("X-Internal-Token", equalTo("test-card-plugin-token-0123456789abcdef"))
                .withHeader("Content-Type", equalTo("application/json"))
                .withRequestBody(equalToJson("""
                        {"pspTransactionId":"%s","pspMerchantId":"MRC-parking","amount":250.00,"currency":"RSD",
                         "config":{"acquirerMerchantId":"%s"}}""".formatted(tx.getPspTransactionId(), ACQUIRER_MERCHANT_ID))));

        PspTransaction saved = fixture.reload(tx);
        assertThat(saved.getStatus()).isEqualTo(TransactionStatus.REDIRECTED);
        assertThat(saved.getPaymentMethod()).isEqualTo("CARD");
        assertThat(saved.getPaymentId()).isEqualTo(PAYMENT_ID);
        assertThat(saved.getPaymentUrl()).isEqualTo(FORM_URL);
        assertThat(saved.getStan()).isEqualTo("000042");
        assertThat(saved.getPspTimestamp()).isEqualTo("2026-12-06T10:00:00.123456Z");
        assertThat(events(tx)).hasSize(2).last().satisfies(e -> {
            assertThat(e.getFromStatus()).isEqualTo(TransactionStatus.INITIATED);
            assertThat(e.getToStatus()).isEqualTo(TransactionStatus.REDIRECTED);
            assertThat(e.getSource()).isEqualTo(EventSource.CHECKOUT);
            assertThat(e.getDetail()).isEqualTo("CARD");
        });

        view(tx.getPspTransactionId())
                .andExpect(jsonPath("$.status").value("REDIRECTED"))
                .andExpect(jsonPath("$.paymentMethod").value("CARD"))
                .andExpect(jsonPath("$.paymentUrl").value(FORM_URL))
                .andExpect(jsonPath("$.methods", hasSize(0)));
    }

    @Test
    void ponovljenIzborIsteMetodeVracaIstuFormuADrugaMetodaDaje409() throws Exception {
        stubPluginOk(tx.getPspTransactionId());
        choose(tx.getPspTransactionId(), "CARD").andExpect(status().isOk());

        choose(tx.getPspTransactionId(), "CARD")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentUrl").value(FORM_URL));
        choose(tx.getPspTransactionId(), "QR")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Način plaćanja je već izabran"));

        SERVER.verify(1, postRequestedFor(urlEqualTo("/card/api/payments")));
        assertThat(events(tx)).hasSize(2);
    }

    @Test
    void nepodrzanaIliNeispravnaMetoda() throws Exception {
        choose(tx.getPspTransactionId(), "QR").andExpect(status().isBadRequest());
        choose(tx.getPspTransactionId(), "NEPOSTOJI").andExpect(status().isBadRequest());
        choose(tx.getPspTransactionId(), "C1").andExpect(status().isBadRequest());
        assertThat(fixture.reload(tx).getPaymentMethod()).isNull();
        assertThat(SERVER.getAllServeEvents()).isEmpty();
    }

    @Test
    void pluginTrajnoOdbijeInitTransakcijaIdeUError() throws Exception {
        SERVER.stubFor(WireMock.post(urlEqualTo("/card/api/payments"))
                .willReturn(aResponse().withStatus(422).withHeader("Content-Type", "application/json")
                        .withBody("{\"message\":\"Banka ne poznaje prodavca\"}")));

        choose(tx.getPspTransactionId(), "CARD")
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.message").value("Plaćanje ovim načinom trenutno nije moguće"));

        PspTransaction saved = fixture.reload(tx);
        assertThat(saved.getStatus()).isEqualTo(TransactionStatus.ERROR);
        assertThat(events(tx)).last().satisfies(e -> {
            assertThat(e.getToStatus()).isEqualTo(TransactionStatus.ERROR);
            assertThat(e.getSource()).isEqualTo(EventSource.PLUGIN);
            assertThat(e.getDetail()).isEqualTo("CARD: init odbijen (422)");
        });
        choose(tx.getPspTransactionId(), "CARD")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Plaćanje je završeno"));
        view(tx.getPspTransactionId()).andExpect(jsonPath("$.status").value("ERROR"))
                .andExpect(jsonPath("$.methods", hasSize(0)));
    }

    @Test
    void privremenaGreskaPluginaPonistavaIzborIDozvoljavaPonovniPokusaj() throws Exception {
        for (int pluginStatus : new int[]{503, 500, 401, 404}) {
            SERVER.resetAll();
            SERVER.stubFor(WireMock.post(urlEqualTo("/card/api/payments"))
                    .willReturn(aResponse().withStatus(pluginStatus)));

            choose(tx.getPspTransactionId(), "CARD")
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.message").value("Servis za plaćanje trenutno nije dostupan, pokušajte ponovo"));
            PspTransaction saved = fixture.reload(tx);
            assertThat(saved.getStatus()).isEqualTo(TransactionStatus.INITIATED);
            assertThat(saved.getPaymentMethod()).isNull();
        }
        assertThat(events(tx)).hasSize(1);

        SERVER.resetAll();
        stubPluginOk(tx.getPspTransactionId());
        choose(tx.getPspTransactionId(), "CARD").andExpect(status().isOk());
    }

    @Test
    void timeoutINeispravanOdgovorPluginaSuPrivremenaGreska() throws Exception {
        SERVER.stubFor(WireMock.post(urlEqualTo("/card/api/payments"))
                .willReturn(aResponse().withStatus(201).withFixedDelay(3000)
                        .withHeader("Content-Type", "application/json").withBody(pluginBody(tx.getPspTransactionId()))));
        choose(tx.getPspTransactionId(), "CARD").andExpect(status().isServiceUnavailable());

        for (String bad : new String[]{
                pluginBody(tx.getPspTransactionId()).replace(FORM_URL, "javascript:alert(1)"),
                pluginBody(UUID.randomUUID()),
                pluginBody(tx.getPspTransactionId()).replace(PAYMENT_ID, ""),
                "nije json"}) {
            SERVER.resetAll();
            SERVER.stubFor(WireMock.post(urlEqualTo("/card/api/payments"))
                    .willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json").withBody(bad)));
            choose(tx.getPspTransactionId(), "CARD").andExpect(status().isServiceUnavailable());
        }
        assertThat(fixture.reload(tx).getStatus()).isEqualTo(TransactionStatus.INITIATED);
        assertThat(fixture.reload(tx).getPaymentUrl()).isNull();
    }

    // ---- istek ----

    @Test
    void istekliRokSeProveravaLenjo() throws Exception {
        fixture.expire(tx);

        view(tx.getPspTransactionId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EXPIRED"))
                .andExpect(jsonPath("$.methods", hasSize(0)));
        choose(tx.getPspTransactionId(), "CARD")
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.message").value("Rok za plaćanje je istekao"));

        assertThat(events(tx)).hasSize(2).last().satisfies(e -> {
            assertThat(e.getToStatus()).isEqualTo(TransactionStatus.EXPIRED);
            assertThat(e.getSource()).isEqualTo(EventSource.SYSTEM);
        });
        assertThat(SERVER.getAllServeEvents()).isEmpty();
    }

    @Test
    void periodicniPosaoProglasavaIstekleTransakcije() throws Exception {
        PspTransaction second = fixture.transaction(parking, "ORD-2");
        PspTransaction fresh = fixture.transaction(parking, "ORD-3");
        PspTransaction redirected = fixture.transaction(parking, "ORD-4");
        stubPluginOk(redirected.getPspTransactionId());
        choose(redirected.getPspTransactionId(), "CARD").andExpect(status().isOk());
        fixture.expire(tx);
        fixture.expire(second);
        fixture.expire(redirected);

        expiryJob.run();
        expiryJob.run();

        assertThat(fixture.reload(tx).getStatus()).isEqualTo(TransactionStatus.EXPIRED);
        assertThat(fixture.reload(second).getStatus()).isEqualTo(TransactionStatus.EXPIRED);
        assertThat(fixture.reload(fresh).getStatus()).isEqualTo(TransactionStatus.INITIATED);
        // kupac je na formi banke: o ishodu odlučuje plugin, ne rok za izbor metode
        assertThat(fixture.reload(redirected).getStatus()).isEqualTo(TransactionStatus.REDIRECTED);
        assertThat(events(tx)).hasSize(2);
    }

    // ---- CORS ----

    @Test
    void corsDozvoljavaSamoCheckoutOrigin() throws Exception {
        mvc.perform(options("/checkout/api/{id}/methods/CARD", tx.getPspTransactionId())
                        .header("Origin", "https://localhost:4202")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://localhost:4202"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));
        mvc.perform(get("/checkout/api/{id}", tx.getPspTransactionId()).header("Origin", "https://localhost:4202"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://localhost:4202"));

        mvc.perform(options("/checkout/api/{id}", tx.getPspTransactionId())
                        .header("Origin", "http://evil.example")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden());
        // dashboard (4200) i dalje radi na svojim putanjama
        mvc.perform(options("/api/client/webhook")
                        .header("Origin", "https://localhost:4200")
                        .header("Access-Control-Request-Method", "PUT"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://localhost:4200"));
    }

    @Test
    void formaNapravljenaPosleTimeoutaSePrihvataKadKupacPonovoIzabereKarticu() throws Exception {
        // 1. poziv: plugin napravi formu (201), ali Core ne dočeka odgovor (timeout 2 s)
        SERVER.stubFor(WireMock.post(urlEqualTo("/card/api/payments"))
                .inScenario("timeout").whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("forma-postoji")
                .willReturn(aResponse().withStatus(201).withFixedDelay(3000)
                        .withHeader("Content-Type", "application/json").withBody(pluginBody(tx.getPspTransactionId()))));
        // 2. poziv: isti pspTransactionId, plugin idempotentno vraća istu formu (200)
        SERVER.stubFor(WireMock.post(urlEqualTo("/card/api/payments"))
                .inScenario("timeout").whenScenarioStateIs("forma-postoji")
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Content-Type", "application/json").withBody(pluginBody(tx.getPspTransactionId()))));

        choose(tx.getPspTransactionId(), "CARD").andExpect(status().isServiceUnavailable());
        assertThat(fixture.reload(tx).getPaymentMethod()).isNull();

        choose(tx.getPspTransactionId(), "CARD")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentUrl").value(FORM_URL));

        List<LoggedRequest> calls =
                SERVER.findAll(postRequestedFor(urlEqualTo("/card/api/payments")));
        assertThat(calls).hasSize(2);
        assertThat(calls.get(0).getBodyAsString()).isEqualTo(calls.get(1).getBodyAsString());
        PspTransaction saved = fixture.reload(tx);
        assertThat(saved.getStatus()).isEqualTo(TransactionStatus.REDIRECTED);
        assertThat(saved.getPaymentId()).isEqualTo(PAYMENT_ID);
        assertThat(events(tx)).hasSize(2);
    }
}
