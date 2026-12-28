package com.example.card_plugin.controller;

import com.example.card_plugin.model.CardPayment;
import com.example.card_plugin.model.CardPaymentStatus;
import com.example.card_plugin.security.InternalTokenFilter;
import com.example.card_plugin.service.Reconciler;
import com.example.card_plugin.support.ApiTestBase;
import com.example.card_plugin.support.WireMockServers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** POST /card/api/payments/{id}/refund i mapiranje bankinog REFUNDED. */
class RefundApiTest extends ApiTestBase {

    private static final String BANK_REFUND_PATH = "/bank/api/refunds";

    @Autowired
    private Reconciler reconciler;

    @Test
    void ponovljenRefundVracaIstiIshod() throws Exception {
        CardPayment p = succeeded("250.00");
        stubBankRefundOk(p);
        stubCoreAccepts();

        refund(p).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REFUNDED"));
        refund(p).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REFUNDED"));

        assertThat(repository.findStatus(p.getPspTransactionId())).contains(CardPaymentStatus.REFUNDED);
        WireMockServers.BANK.verify(1, postRequestedFor(urlPathEqualTo(BANK_REFUND_PATH)));
        WireMockServers.CORE.verify(1, postRequestedFor(urlPathEqualTo(coreStatusPath(p.getPspTransactionId()))));
    }

    @Test
    void refundSamoZaSuccess() throws Exception {
        CardPayment pending = initPending("80.00");
        refund(pending).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Refundacija je moguća samo za SUCCESS"));

        CardPayment failed = initPending("90.00");
        stubBankStatus(failed, "DECLINED");
        stubCoreAccepts();
        mockMvc.perform(get("/card/api/payments/{id}", failed.getPspTransactionId())
                        .header(InternalTokenFilter.HEADER, TOKEN))
                .andExpect(jsonPath("$.status").value("FAILED"));
        refund(failed).andExpect(status().isConflict());
    }

    @Test
    void bankaDolePaGoreReconcilerZavrsavaRefundaciju() throws Exception {
        CardPayment p = succeeded("120.00");
        WireMockServers.BANK.stubFor(post(urlPathEqualTo(BANK_REFUND_PATH)).willReturn(aResponse().withStatus(500)));

        refund(p).andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("REFUND_PENDING"));
        assertThat(repository.findStatus(p.getPspTransactionId())).contains(CardPaymentStatus.REFUND_PENDING);
        WireMockServers.CORE.verify(0, postRequestedFor(urlPathEqualTo(coreStatusPath(p.getPspTransactionId()))));

        WireMockServers.BANK.resetAll();
        stubBankRefundOk(p);
        stubCoreAccepts();
        reconciler.reconcileOnce();

        assertThat(repository.findStatus(p.getPspTransactionId())).contains(CardPaymentStatus.REFUNDED);
        WireMockServers.CORE.verify(1, postRequestedFor(urlPathEqualTo(coreStatusPath(p.getPspTransactionId()))));
    }

    @Test
    void refundiranStatusIzUpitaBankeNeVracaSuccessNiError() throws Exception {
        CardPayment p = succeeded("60.00");
        WireMockServers.BANK.stubFor(post(urlPathEqualTo(BANK_REFUND_PATH)).willReturn(aResponse().withStatus(500)));
        refund(p).andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("REFUND_PENDING"));

        stubBankStatus(p, "REFUNDED");
        stubCoreAccepts();
        mockMvc.perform(get("/card/api/payments/{id}", p.getPspTransactionId())
                        .header(InternalTokenFilter.HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"));
        assertThat(repository.findStatus(p.getPspTransactionId())).contains(CardPaymentStatus.REFUNDED);

        stubBankStatus(p, "RESERVED");
        mockMvc.perform(get("/card/api/payments/{id}", p.getPspTransactionId())
                        .header(InternalTokenFilter.HEADER, TOKEN))
                .andExpect(jsonPath("$.status").value("REFUNDED"));

        stubBankStatus(p, "ERROR");
        mockMvc.perform(get("/card/api/payments/{id}", p.getPspTransactionId())
                        .header(InternalTokenFilter.HEADER, TOKEN))
                .andExpect(jsonPath("$.status").value("REFUNDED"));
        assertThat(repository.findStatus(p.getPspTransactionId())).contains(CardPaymentStatus.REFUNDED);
    }

    @Test
    void successSeNePitaPonovoNaUpitStatusa() throws Exception {
        CardPayment p = succeeded("40.00");
        stubBankStatus(p, "ERROR");

        mockMvc.perform(get("/card/api/payments/{id}", p.getPspTransactionId())
                        .header(InternalTokenFilter.HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"));
        assertThat(repository.findStatus(p.getPspTransactionId())).contains(CardPaymentStatus.SUCCESS);
        WireMockServers.BANK.verify(0, getRequestedFor(urlPathEqualTo(BANK_STATUS_PATH)));
    }

    private CardPayment succeeded(String amount) throws Exception {
        CardPayment p = initPending(amount);
        stubBankStatus(p, "RESERVED");
        stubCoreAccepts();
        mockMvc.perform(get("/card/api/payments/{id}", p.getPspTransactionId())
                        .header(InternalTokenFilter.HEADER, TOKEN))
                .andExpect(jsonPath("$.status").value("SUCCESS"));
        WireMockServers.BANK.resetAll();
        WireMockServers.CORE.resetAll();
        return repository.findById(p.getId()).orElseThrow();
    }

    private void stubBankRefundOk(CardPayment p) {
        WireMockServers.BANK.stubFor(post(urlPathEqualTo(BANK_REFUND_PATH))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"paymentId":"%s","merchantId":"%s","stan":"%s","pspTimestamp":"%s",
                                 "globalTransactionId":"%s","amount":%s,"currency":"%s","status":"REFUNDED"}
                                """.formatted(p.getPaymentId(), p.getAcquirerMerchantId(), p.getStan(),
                                p.getPspTimestamp(), GTID, p.getAmount().toPlainString(), p.getCurrency()))));
    }

    private ResultActions refund(CardPayment p) throws Exception {
        return mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .post("/card/api/payments/{id}/refund", p.getPspTransactionId())
                .header(InternalTokenFilter.HEADER, TOKEN));
    }
}
