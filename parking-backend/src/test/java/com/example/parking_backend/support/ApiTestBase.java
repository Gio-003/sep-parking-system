package com.example.parking_backend.support;

import com.example.parking_backend.order.ParkingOrder;
import com.example.parking_backend.order.ParkingOrderRepository;
import com.example.parking_backend.zone.ParkingZoneRepository;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Zajednička osnova za API testove nad H2, sa WireMock-om umesto PSP-a. Sve klase koje je
 * nasleđuju dele isti Spring kontekst; svaki test pravi svog korisnika (nasumičan email), pa se
 * podaci testova ne mešaju.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestClockConfig.class)
public abstract class ApiTestBase {

    protected static final String PSP_TX_PATH = "/api/v1/transactions";
    protected static final String PASSWORD = "Lozinka123";

    @Autowired protected MockMvc mockMvc;
    @Autowired protected MutableClock clock;
    @Autowired protected ParkingZoneRepository zones;
    @Autowired protected ParkingOrderRepository orders;

    @DynamicPropertySource
    static void externalSystems(DynamicPropertyRegistry registry) {
        registry.add("parking.psp.base-url", WireMockServers.PSP::baseUrl);
    }

    @BeforeEach
    void resetExternalSystems() {
        WireMockServers.PSP.resetAll();
        clock.reset();
    }

    // --- korisnici i vozila ---

    protected String newUser() throws Exception {
        return register("korisnik-" + UUID.randomUUID() + "@example.com");
    }

    protected String register(String email) throws Exception {
        String body = mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","fullName":"Pera Perić","password":"%s"}""".formatted(email, PASSWORD)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }

    protected String login(String email) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}""".formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }

    protected long addVehicle(String token, String registration) throws Exception {
        String body = mockMvc.perform(post("/api/vehicles").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"registration\":\"%s\"}".formatted(registration)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    protected static String bearer(String token) {
        return "Bearer " + token;
    }

    protected long zoneId(String code) {
        return zones.findAll().stream().filter(z -> z.getCode().equals(code)).findFirst().orElseThrow().getId();
    }

    // --- porudžbine ---

    protected ResultActions postOrder(String token, long zoneId, long vehicleId, int minutes, String expectedAmount)
            throws Exception {
        return mockMvc.perform(post("/api/orders").header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"zoneId":%d,"vehicleId":%d,"durationMinutes":%d,"expectedAmount":%s}"""
                        .formatted(zoneId, vehicleId, minutes, expectedAmount)));
    }

    /** Porudžbina u statusu PENDING kroz pravi tok (PSP iz WireMock-a); vraća merchantOrderId. */
    protected String pendingOrder(String token, long vehicleId, String zoneCode, int minutes, String amount)
            throws Exception {
        stubPspInitCreated();
        String body = postOrder(token, zoneId(zoneCode), vehicleId, minutes, amount)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        WireMockServers.PSP.resetAll();
        return JsonPath.read(body, "$.merchantOrderId");
    }

    protected ParkingOrder order(String merchantOrderId) {
        return orders.findByMerchantOrderId(merchantOrderId).orElseThrow();
    }

    protected ResultActions getOrder(String token, String merchantOrderId) throws Exception {
        return mockMvc.perform(get("/api/orders/" + merchantOrderId).header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    // --- PSP (WireMock) ---

    /** PSP pravi transakciju i vraća merchantOrderId, iznos i valutu iz zahteva (kao pravi PSP). */
    protected void stubPspInitCreated() {
        stubPspInit(aResponse().withStatus(201).withHeader("Content-Type", "application/json")
                .withBody("""
                        {"pspTransactionId":"{{randomValue type='UUID'}}",
                         "merchantOrderId":"{{jsonPath request.body '$.merchantOrderId'}}",
                         "status":"INITIATED",
                         "amount":{{jsonPath request.body '$.amount'}},
                         "currency":"{{jsonPath request.body '$.currency'}}",
                         "paymentPageUrl":"http://localhost:4202/checkout/{{randomValue type='UUID'}}",
                         "expiresAt":"2026-12-02T10:15:00Z"}"""));
    }

    protected void stubPspInit(ResponseDefinitionBuilder response) {
        WireMockServers.PSP.stubFor(WireMock.post(urlPathEqualTo(PSP_TX_PATH)).willReturn(response));
    }

    /** PSP na upit statusa vraća dati status za porudžbinu. */
    protected void stubPspStatus(ParkingOrder o, String status) {
        boolean outcome = status.equals("SUCCESS") || status.equals("FAILED") || status.equals("ERROR")
                || status.equals("REFUNDED");
        WireMockServers.PSP.stubFor(WireMock.get(urlPathEqualTo(PSP_TX_PATH))
                .withQueryParam("merchantOrderId", WireMock.equalTo(o.getMerchantOrderId()))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"pspTransactionId":"%s","merchantOrderId":"%s","status":"%s","amount":%s,
                                 "currency":"%s","paymentMethod":%s,"globalTransactionId":%s,"acquirerTimestamp":%s,
                                 "createdAt":"2026-12-02T10:00:00Z","updatedAt":"2026-12-02T10:01:00Z"}"""
                                .formatted(o.getPspTransactionId(), o.getMerchantOrderId(), status,
                                        o.getAmount().toPlainString(), o.getCurrency(),
                                        outcome ? "\"CARD\"" : "null",
                                        outcome ? "\"9d2e5f1a-0000-4000-8000-000000000002\"" : "null",
                                        outcome ? "\"2026-12-02T10:01:05Z\"" : "null"))));
    }

    /** PSP na POST refund vraća dati HTTP kod i status. */
    protected void stubPspRefund(ParkingOrder o, int http, String status) {
        WireMockServers.PSP.stubFor(WireMock.post(urlPathEqualTo(PSP_TX_PATH + "/" + o.getPspTransactionId() + "/refund"))
                .willReturn(aResponse().withStatus(http).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"pspTransactionId":"%s","merchantOrderId":"%s","status":"%s","amount":%s,
                                 "currency":"%s","paymentMethod":"CARD","globalTransactionId":"9d2e5f1a-0000-4000-8000-000000000002",
                                 "acquirerTimestamp":"2026-12-02T10:01:05Z",
                                 "createdAt":"2026-12-02T10:00:00Z","updatedAt":"2026-12-02T10:01:00Z"}"""
                                .formatted(o.getPspTransactionId(), o.getMerchantOrderId(), status,
                                        o.getAmount().toPlainString(), o.getCurrency()))));
    }

    protected void stubPspRefundUnavailable(ParkingOrder o) {
        WireMockServers.PSP.stubFor(WireMock.post(urlPathEqualTo(PSP_TX_PATH + "/" + o.getPspTransactionId() + "/refund"))
                .willReturn(aResponse().withStatus(503)));
    }

    // --- webhook ---

    protected ResultActions webhook(String body) throws Exception {
        return webhook(body, Webhooks.signature(Webhooks.SECRET, clock.instant().getEpochSecond(), body));
    }

    protected ResultActions webhook(String body, String signature) throws Exception {
        var request = post("/api/payments/webhook").contentType(MediaType.APPLICATION_JSON).content(body);
        if (signature != null) {
            request.header("X-PSP-Signature", signature);
        }
        return mockMvc.perform(request);
    }

    /** Webhook sa ishodom za porudžbinu, sa njenim pspTransactionId, iznosom i valutom. */
    protected ResultActions webhookFor(String merchantOrderId, String status) throws Exception {
        ParkingOrder o = order(merchantOrderId);
        return webhook(Webhooks.event(UUID.randomUUID().toString(), merchantOrderId,
                o.getPspTransactionId().toString(), status, o.getAmount().toPlainString(), o.getCurrency()));
    }
}
