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
 * Zajednička osnova za API testove nad H2, sa WireMock-om umesto banke. Sve klase koje je
 * nasleđuju dele isti Spring kontekst.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestClockConfig.class)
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
    }

    @BeforeEach
    void resetExternalSystems() {
        WireMockServers.BANK.resetAll();
        clock.reset();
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
