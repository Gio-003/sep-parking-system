package com.example.paypal_plugin;

import com.example.paypal_plugin.model.PayPalPaymentStatus;
import com.example.paypal_plugin.repository.PayPalPaymentRepository;
import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class PayPalFlowTest {

    static final WireMockServer PAYPAL = start();
    static final WireMockServer CORE = start();
    static final String TOKEN = "test-internal-token-0123456789abcdef0123";

    @Autowired MockMvc mvc;
    @Autowired PayPalPaymentRepository repository;

    private static WireMockServer start() {
        WireMockServer server = new WireMockServer(options().dynamicPort());
        server.start();
        return server;
    }

    @DynamicPropertySource
    static void urls(DynamicPropertyRegistry registry) {
        registry.add("paypal.api.base-url", PAYPAL::baseUrl);
        registry.add("paypal.core.base-url", CORE::baseUrl);
    }

    @BeforeEach
    void reset() {
        PAYPAL.resetAll();
        CORE.resetAll();
        repository.deleteAll();
        PAYPAL.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post("/v1/oauth2/token")
                .willReturn(okJson("{\"access_token\":\"t\",\"expires_in\":3600}")));
        PAYPAL.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post("/v2/checkout/orders")
                .willReturn(okJson("""
                        {"id":"ORDER1","status":"PAYER_ACTION_REQUIRED",
                         "links":[{"rel":"payer-action","href":"https://paypal.test/approve"}]}""")));
        CORE.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlPathMatching("/api/internal/.+"))
                .willReturn(ok()));
    }

    private UUID init() throws Exception {
        UUID id = UUID.randomUUID();
        mvc.perform(post("/paypal/api/payments").header("X-Internal-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(body(id, "250.00")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentId").value("ORDER1"));
        return id;
    }

    private static String body(UUID id, String amount) {
        return """
                {"pspTransactionId":"%s","pspMerchantId":"MRC-1","amount":%s,"currency":"RSD","config":{}}
                """.formatted(id, amount);
    }

    private void orderApproved() {
        PAYPAL.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get("/v2/checkout/orders/ORDER1")
                .willReturn(okJson("{\"id\":\"ORDER1\",\"status\":\"APPROVED\"}")));
    }

    private void captureReturns(String status) {
        PAYPAL.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post("/v2/checkout/orders/ORDER1/capture")
                .willReturn(okJson("""
                        {"id":"ORDER1","status":"COMPLETED","purchase_units":[{"payments":{"captures":[
                          {"id":"CAP1","status":"%s","amount":{"currency_code":"EUR","value":"2.14"},
                           "create_time":"2026-12-24T10:00:00Z"}]}}]}""".formatted(status))));
    }

    private PayPalPaymentStatus statusOf(UUID id) {
        return repository.findByPspTransactionId(id).orElseThrow().getStatus();
    }

    @Test
    void initConvertsRsdAndIsIdempotent() throws Exception {
        UUID id = init();
        mvc.perform(post("/paypal/api/payments").header("X-Internal-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(body(id, "250.00")))
                .andExpect(status().isOk());
        mvc.perform(post("/paypal/api/payments").header("X-Internal-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(body(id, "1.00")))
                .andExpect(status().isConflict());
        PAYPAL.verify(1, postRequestedFor(urlEqualTo("/v2/checkout/orders"))
                .withRequestBody(matchingJsonPath("$.purchase_units[0].amount.value", equalTo("2.14"))));
    }

    @Test
    void returnCapturesOnceAndNotifiesCore() throws Exception {
        UUID id = init();
        orderApproved();
        captureReturns("COMPLETED");
        for (int i = 0; i < 2; i++) {
            mvc.perform(get("/paypal/return").param("token", "ORDER1"))
                    .andExpect(status().isFound())
                    .andExpect(header().string("Location", "http://psp.test/checkout/" + id + "/return"));
        }
        assertThat(statusOf(id)).isEqualTo(PayPalPaymentStatus.SUCCESS);
        PAYPAL.verify(1, postRequestedFor(urlEqualTo("/v2/checkout/orders/ORDER1/capture")));
        CORE.verify(1, postRequestedFor(urlPathMatching("/api/internal/.+"))
                .withRequestBody(matchingJsonPath("$.globalTransactionId", equalTo("CAP1"))));
    }

    @Test
    void cancelledPaymentIsNeverCaptured() throws Exception {
        UUID id = init();
        mvc.perform(get("/paypal/cancel").param("token", "ORDER1")).andExpect(status().isFound());
        orderApproved();
        mvc.perform(get("/paypal/return").param("token", "ORDER1")).andExpect(status().isFound());
        assertThat(statusOf(id)).isEqualTo(PayPalPaymentStatus.FAILED);
        PAYPAL.verify(0, postRequestedFor(urlEqualTo("/v2/checkout/orders/ORDER1/capture")));
    }

    @Test
    void captureErrorIsRetriedLater() throws Exception {
        UUID id = init();
        orderApproved();
        PAYPAL.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post("/v2/checkout/orders/ORDER1/capture")
                .willReturn(serverError()));
        mvc.perform(get("/paypal/return").param("token", "ORDER1")).andExpect(status().isFound());
        assertThat(statusOf(id)).isEqualTo(PayPalPaymentStatus.CAPTURING);

        captureReturns("COMPLETED");
        mvc.perform(get("/paypal/api/payments/" + id).header("X-Internal-Token", TOKEN))
                .andExpect(jsonPath("$.status").value("SUCCESS"));
    }

    @Test
    void apiRequiresInternalToken() throws Exception {
        mvc.perform(get("/paypal/api/payments/" + UUID.randomUUID())).andExpect(status().isUnauthorized());
    }
}
