package com.example.card_plugin.support;

import com.example.card_plugin.repository.CardPaymentRepository;
import com.example.card_plugin.security.InternalTokenFilter;
import com.github.tomakehurst.wiremock.client.MappingBuilder;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;

/**
 * Zajednička osnova za API testove nad H2, sa WireMock-om umesto banke i PSP Core-a. Sve klase
 * koje je nasleđuju dele isti Spring kontekst. Javljanje Core-u ide sinhrono ({@link TestAsyncConfig}),
 * pa je posle odgovora plugina poziv Core-u već završen.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestClockConfig.class, TestAsyncConfig.class})
public abstract class ApiTestBase {

    protected static final String TOKEN = "test-internal-token-0123456789abcdef0123";
    protected static final String PAYMENT_URL_BASE = "http://localhost:4201/pay/";
    protected static final String BANK_CREATE_PATH = "/bank/api/payment-requests";
    protected static final String BANK_STATUS_PATH = "/bank/api/transactions";

    @Autowired protected MockMvc mockMvc;
    @Autowired protected MutableClock clock;
    @Autowired protected CardPaymentRepository repository;

    @DynamicPropertySource
    static void externalSystems(DynamicPropertyRegistry registry) {
        registry.add("card.bank.base-url", WireMockServers.BANK::baseUrl);
        registry.add("card.core.base-url", WireMockServers.CORE::baseUrl);
    }

    @BeforeEach
    void resetExternalSystems() {
        WireMockServers.BANK.resetAll();
        WireMockServers.CORE.resetAll();
        clock.reset();
    }

    protected static String coreStatusPath(UUID pspTransactionId) {
        return "/api/internal/transactions/" + pspTransactionId + "/status";
    }

    /** Pravi plaćanje u statusu PENDING kroz pravi init (banka iz WireMock-a). */
    protected com.example.card_plugin.model.CardPayment initPending(String amount) throws Exception {
        UUID pspTransactionId = UUID.randomUUID();
        stubBankCreates(201);
        postInit(initJson(pspTransactionId, amount))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated());
        WireMockServers.BANK.resetAll();
        return repository.findByPspTransactionId(pspTransactionId).orElseThrow();
    }

    /** Banka na upit za status vraća dati status za dato plaćanje. */
    protected void stubBankStatus(com.example.card_plugin.model.CardPayment p, String bankStatus) {
        boolean hasOutcome = !bankStatus.equals("PENDING") && !bankStatus.equals("EXPIRED");
        WireMockServers.BANK.stubFor(WireMock.get(urlPathEqualTo(BANK_STATUS_PATH))
                .withQueryParam("merchantId", WireMock.equalTo(p.getAcquirerMerchantId()))
                .withQueryParam("stan", WireMock.equalTo(p.getStan()))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"paymentId":"%s","merchantId":"%s","stan":"%s","pspTimestamp":"%s",
                                 "amount":%s,"currency":"%s","status":"%s","globalTransactionId":%s,
                                 "acquirerTimestamp":%s}
                                """.formatted(p.getPaymentId(), p.getAcquirerMerchantId(), p.getStan(),
                                p.getPspTimestamp(), p.getAmount().toPlainString(), p.getCurrency(), bankStatus,
                                hasOutcome ? "\"" + GTID + "\"" : "null",
                                hasOutcome ? "\"2026-12-02T10:05:00Z\"" : "null"))));
    }

    protected static final UUID GTID = UUID.fromString("9d2e0000-0000-4000-8000-000000000001");

    protected void stubCoreAccepts() {
        stubCore(aResponse().withStatus(200));
    }

    protected void stubCore(ResponseDefinitionBuilder response) {
        WireMockServers.CORE.stubFor(WireMock.post(WireMock.urlPathMatching("/api/internal/transactions/.+/status"))
                .willReturn(response));
    }

    protected static String initJson(UUID pspTransactionId, String amount, String currency,
                                     String acquirerMerchantId) {
        return """
                {"pspTransactionId":"%s","pspMerchantId":"%s","amount":%s,"currency":"%s",
                 "config":{"acquirerMerchantId":"%s"}}
                """.formatted(pspTransactionId, TestPayments.PSP_MERCHANT_ID, amount, currency, acquirerMerchantId);
    }

    protected static String initJson(UUID pspTransactionId, String amount) {
        return initJson(pspTransactionId, amount, "RSD", TestPayments.ACQUIRER_MERCHANT_ID);
    }

    protected ResultActions postInit(String json) throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders.post("/card/api/payments")
                .header(InternalTokenFilter.HEADER, TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    /** Banka izdaje formu sa datim PAYMENT_ID-em; rok je 15 min od trenutnog vremena testa. */
    protected UUID stubBankCreates(int httpStatus) {
        UUID paymentId = UUID.randomUUID();
        stubBankCreate(aResponse().withStatus(httpStatus)
                .withHeader("Content-Type", "application/json")
                .withBody("""
                        {"paymentId":"%s","paymentUrl":"%s%s","expiresAt":"%s"}
                        """.formatted(paymentId, PAYMENT_URL_BASE, paymentId,
                        clock.instant().plusSeconds(900))));
        return paymentId;
    }

    protected void stubBankCreate(ResponseDefinitionBuilder response) {
        WireMockServers.BANK.stubFor(bankCreate().willReturn(response));
    }

    protected static MappingBuilder bankCreate() {
        return WireMock.post(urlPathEqualTo(BANK_CREATE_PATH));
    }

    protected static ResponseDefinitionBuilder bankError(int status, String message) {
        return aResponse().withStatus(status).withHeader("Content-Type", "application/json")
                .withBody("""
                        {"timestamp":"2026-12-02T10:00:00Z","status":%d,"error":"x","message":"%s","fieldErrors":[]}
                        """.formatted(status, message));
    }
}
