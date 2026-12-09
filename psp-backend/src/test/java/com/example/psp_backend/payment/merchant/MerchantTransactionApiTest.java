package com.example.psp_backend.payment.merchant;

import com.example.psp_backend.common.util.ApiKeyGenerator;
import com.example.psp_backend.model.Client;
import com.example.psp_backend.payment.transaction.EventSource;
import com.example.psp_backend.payment.transaction.PspTransaction;
import com.example.psp_backend.payment.transaction.PspTransactionRepository;
import com.example.psp_backend.payment.transaction.TransactionEvent;
import com.example.psp_backend.payment.transaction.TransactionEventRepository;
import com.example.psp_backend.payment.transaction.TransactionStatus;
import com.example.psp_backend.repository.ClientRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static com.example.psp_backend.payment.support.TestClients.client;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class MerchantTransactionApiTest {

    private static final String API_KEY = "parking-api-key-0123456789abcdefghijklmnop";
    private static final String OTHER_KEY = "drugi-prodavac-kljuc-0123456789abcdefghij";
    private static final String CHECKOUT_URL = "https://localhost:4202/checkout/";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ClientRepository clients;
    @Autowired
    private PspTransactionRepository transactions;
    @Autowired
    private TransactionEventRepository events;

    private Client parking;
    private Client other;

    @BeforeEach
    void setUp() {
        parking = client("MRC-parking");
        parking.setApiKeyHash(ApiKeyGenerator.sha256(API_KEY));
        parking = clients.save(parking);
        other = client("MRC-other");
        other.setApiKeyHash(ApiKeyGenerator.sha256(OTHER_KEY));
        other = clients.save(other);
    }

    @AfterEach
    void tearDown() {
        events.deleteAll();
        transactions.deleteAll();
        clients.deleteAll();
    }

    private static MockHttpServletRequestBuilder asParking(MockHttpServletRequestBuilder request) {
        return request.header("X-Merchant-Id", "MRC-parking").header("X-Api-Key", API_KEY);
    }

    private static MockHttpServletRequestBuilder asOther(MockHttpServletRequestBuilder request) {
        return request.header("X-Merchant-Id", "MRC-other").header("X-Api-Key", OTHER_KEY);
    }

    private static String body(String orderId, String amount, String currency, Instant merchantTimestamp) {
        return """
                {"merchantOrderId":"%s","amount":%s,"currency":"%s","merchantTimestamp":"%s"}"""
                .formatted(orderId, amount, currency, merchantTimestamp);
    }

    private ResultActions init(MockHttpServletRequestBuilder request, String json) throws Exception {
        return mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions init(String json) throws Exception {
        return init(asParking(post("/api/v1/transactions")), json);
    }

    private static String ok(String orderId) {
        return body(orderId, "250.00", "RSD", Instant.now().minusSeconds(5));
    }

    // ---- POST /api/v1/transactions ----

    @Test
    void novaTransakcijaDaje201IUpisujeDogadjaj() throws Exception {
        Instant before = Instant.now().truncatedTo(ChronoUnit.MICROS);
        String response = init(ok("ORD-2026-000123"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.merchantOrderId").value("ORD-2026-000123"))
                .andExpect(jsonPath("$.status").value("INITIATED"))
                .andExpect(jsonPath("$.currency").value("RSD"))
                .andReturn().getResponse().getContentAsString();

        assertThat(response).contains("\"amount\":250.00");
        UUID id = UUID.fromString(JsonPath.read(response, "$.pspTransactionId"));
        assertThat((String) JsonPath.read(response, "$.paymentPageUrl")).isEqualTo(CHECKOUT_URL + id);

        PspTransaction saved = transactions.findByPspTransactionId(id).orElseThrow();
        assertThat(saved.getCreatedAt()).isAfterOrEqualTo(before);
        assertThat(saved.getExpiresAt()).isEqualTo(saved.getCreatedAt().plus(Duration.ofMinutes(15)));
        assertThat(Instant.parse(JsonPath.read(response, "$.expiresAt"))).isEqualTo(saved.getExpiresAt());
        assertThat(saved.getPaymentMethod()).isNull();

        List<TransactionEvent> log = events.findByTransactionIdOrderByIdAsc(saved.getId());
        assertThat(log).singleElement().satisfies(e -> {
            assertThat(e.getFromStatus()).isNull();
            assertThat(e.getToStatus()).isEqualTo(TransactionStatus.INITIATED);
            assertThat(e.getSource()).isEqualTo(EventSource.MERCHANT);
            assertThat(e.getOccurredAt()).isEqualTo(saved.getCreatedAt());
        });
    }

    @Test
    void ponovljenIstiZahtevDaje200IstuTransakcijuBezNovogDogadjaja() throws Exception {
        String first = init(ok("ORD-1")).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();

        // isti iznos zapisan drugačije (250 umesto 250.00) i drugo vreme porudžbine je i dalje isti zahtev
        String second = init(body("ORD-1", "250", "RSD", Instant.now()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INITIATED"))
                .andReturn().getResponse().getContentAsString();

        assertThat(second).isEqualTo(first);
        assertThat(transactions.count()).isEqualTo(1);
        assertThat(events.count()).isEqualTo(1);
    }

    @Test
    void istiMerchantOrderIdSaDrugimIznosomIliValutomDaje409() throws Exception {
        init(ok("ORD-1")).andExpect(status().isCreated());

        init(body("ORD-1", "250.01", "RSD", Instant.now()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(
                        "Porudžbina sa ovim merchantOrderId već postoji sa drugim iznosom ili valutom"));
        init(body("ORD-1", "250.00", "EUR", Instant.now())).andExpect(status().isConflict());

        assertThat(transactions.count()).isEqualTo(1);
    }

    @Test
    void istiMerchantOrderIdKodDrugogProdavcaJeNovaTransakcija() throws Exception {
        init(ok("ORD-1")).andExpect(status().isCreated());
        init(asOther(post("/api/v1/transactions")), ok("ORD-1")).andExpect(status().isCreated());

        assertThat(transactions.count()).isEqualTo(2);
    }

    @Test
    void neispravnaPoljaDaju400SaImenomPolja() throws Exception {
        Instant now = Instant.now();
        String[][] cases = {
                {body("ORD-1", "0", "RSD", now), "amount"},
                {body("ORD-1", "-5", "RSD", now), "amount"},
                {body("ORD-1", "1.001", "RSD", now), "amount"},
                {body("ORD-1", "1000000000000000", "RSD", now), "amount"},
                {body("ORD-1", "250", "rsd", now), "currency"},
                {body("ORD-1", "250", "GBP", now), "currency"},
                {body("ORD 1", "250", "RSD", now), "merchantOrderId"},
                {body("ORD/1", "250", "RSD", now), "merchantOrderId"},
                {body("", "250", "RSD", now), "merchantOrderId"},
                {body("A".repeat(65), "250", "RSD", now), "merchantOrderId"},
                {"{\"merchantOrderId\":\"ORD-1\",\"currency\":\"RSD\",\"merchantTimestamp\":\"" + now + "\"}", "amount"},
                {"{\"merchantOrderId\":\"ORD-1\",\"amount\":1,\"currency\":\"RSD\"}", "merchantTimestamp"},
                {body("ORD-1", "250", "RSD", now.plus(Duration.ofMinutes(6))), "merchantTimestamp"},
                {body("ORD-1", "250", "RSD", now.minus(Duration.ofHours(24)).minusSeconds(60)), "merchantTimestamp"},
        };
        for (String[] c : cases) {
            init(c[0])
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Neispravan zahtev"))
                    .andExpect(jsonPath("$.fieldErrors", hasSize(1)))
                    .andExpect(jsonPath("$.fieldErrors[0].field").value(c[1]));
        }
        assertThat(transactions.count()).isZero();
    }

    @Test
    void granicneVrednostiProlaze() throws Exception {
        Instant now = Instant.now();
        init(body("A".repeat(64), "0.01", "CHF", now.plus(Duration.ofMinutes(4)))).andExpect(status().isCreated());
        init(body("a.b_c-1", "999999999999999.99", "USD", now.minus(Duration.ofHours(23))))
                .andExpect(status().isCreated());
        init(body("ORD-EUR", "1.5", "EUR", now)).andExpect(status().isCreated())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"amount\":1.50")));
    }

    @Test
    void vremeSaZonomSePretvaraUUtc() throws Exception {
        init("""
                {"merchantOrderId":"ORD-TZ","amount":10,"currency":"RSD","merchantTimestamp":"%s"}"""
                .formatted(Instant.now().atOffset(java.time.ZoneOffset.ofHours(1))))
                .andExpect(status().isCreated());
    }

    @Test
    void vremeBezZoneIPogresanJsonDaju400() throws Exception {
        init("""
                {"merchantOrderId":"ORD-1","amount":10,"currency":"RSD","merchantTimestamp":"2026-12-06T10:00:00"}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Neispravan format zahteva"));
        init("{nije json").andExpect(status().isBadRequest());
        init("""
                {"merchantOrderId":"ORD-1","amount":"deset","currency":"RSD","merchantTimestamp":"%s"}"""
                .formatted(Instant.now())).andExpect(status().isBadRequest());
    }

    @Test
    void bezApiKljucaDaje401() throws Exception {
        mvc.perform(post("/api/v1/transactions").contentType(MediaType.APPLICATION_JSON).content(ok("ORD-1")))
                .andExpect(status().isUnauthorized());
        assertThat(transactions.count()).isZero();
    }

    // ---- GET /api/v1/transactions ----

    @Test
    void upitPoMerchantOrderId() throws Exception {
        String created = init(ok("ORD-1")).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.pspTransactionId");

        mvc.perform(asParking(get("/api/v1/transactions").param("merchantOrderId", "ORD-1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pspTransactionId").value(id))
                .andExpect(jsonPath("$.merchantOrderId").value("ORD-1"))
                .andExpect(jsonPath("$.status").value("INITIATED"))
                .andExpect(jsonPath("$.amount").value(250.00))
                .andExpect(jsonPath("$.paymentMethod").value(nullValue()))
                .andExpect(jsonPath("$.globalTransactionId").value(nullValue()))
                .andExpect(jsonPath("$.createdAt").exists())
                .andExpect(jsonPath("$.updatedAt").exists());
    }

    @Test
    void upitPoGlobalTransactionId() throws Exception {
        String created = init(ok("ORD-1")).andReturn().getResponse().getContentAsString();
        PspTransaction t = transactions.findByPspTransactionId(
                UUID.fromString(JsonPath.read(created, "$.pspTransactionId"))).orElseThrow();
        Instant acquirerTimestamp = Instant.parse("2026-12-06T10:01:05.123456Z");
        t.setPaymentMethod("CARD");
        t.setStatus(TransactionStatus.SUCCESS);
        t.setGlobalTransactionId("GTX-1");
        t.setAcquirerTimestamp(acquirerTimestamp);
        transactions.save(t);

        mvc.perform(asParking(get("/api/v1/transactions").param("globalTransactionId", "GTX-1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.merchantOrderId").value("ORD-1"))
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.paymentMethod").value("CARD"))
                .andExpect(jsonPath("$.globalTransactionId").value("GTX-1"))
                .andExpect(jsonPath("$.acquirerTimestamp").value("2026-12-06T10:01:05.123456Z"));
    }

    @Test
    void tudjaIliNepostojecaTransakcijaDaje404() throws Exception {
        init(ok("ORD-1")).andExpect(status().isCreated());
        PspTransaction t = transactions.findAll().get(0);
        t.setGlobalTransactionId("GTX-1");
        transactions.save(t);

        for (MockHttpServletRequestBuilder request : List.of(
                asOther(get("/api/v1/transactions").param("merchantOrderId", "ORD-1")),
                asOther(get("/api/v1/transactions").param("globalTransactionId", "GTX-1")),
                asParking(get("/api/v1/transactions").param("merchantOrderId", "ORD-nema")),
                asParking(get("/api/v1/transactions").param("globalTransactionId", "GTX-nema")))) {
            mvc.perform(request)
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("Transakcija ne postoji"));
        }
    }

    @Test
    void nijedanIliObaParametraDaju400() throws Exception {
        mvc.perform(asParking(get("/api/v1/transactions"))).andExpect(status().isBadRequest());
        mvc.perform(asParking(get("/api/v1/transactions").param("merchantOrderId", " ")))
                .andExpect(status().isBadRequest());
        mvc.perform(asParking(get("/api/v1/transactions")
                        .param("merchantOrderId", "ORD-1").param("globalTransactionId", "GTX-1")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "Navesti tačno jedan parametar: merchantOrderId ili globalTransactionId"));
    }

    @Test
    void upitBezApiKljucaDaje401() throws Exception {
        mvc.perform(get("/api/v1/transactions").param("merchantOrderId", "ORD-1"))
                .andExpect(status().isUnauthorized());
    }
}
