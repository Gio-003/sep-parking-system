package com.example.card_plugin.controller;

import com.example.card_plugin.model.CardPayment;
import com.example.card_plugin.model.CardPaymentStatus;
import com.example.card_plugin.security.InternalTokenFilter;
import com.example.card_plugin.support.ApiTestBase;
import com.example.card_plugin.support.WireMockServers;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** GET /card/api/payments/{pspTransactionId}: Core pita plugin kad ne dobije (b). */
class PaymentStatusApiTest extends ApiTestBase {

    @Test
    void bezIshodaPitaBankuUpisujeIJavljaCoreu() throws Exception {
        CardPayment p = initPending("250.00");
        stubBankStatus(p, "RESERVED");
        stubCoreAccepts();

        query(p.getPspTransactionId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pspTransactionId").value(p.getPspTransactionId().toString()))
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.paymentId").value(p.getPaymentId().toString()))
                .andExpect(jsonPath("$.globalTransactionId").value(GTID.toString()))
                .andExpect(jsonPath("$.acquirerTimestamp").value("2026-12-02T10:05:00Z"));

        WireMockServers.CORE.verify(1, postRequestedFor(urlPathEqualTo(coreStatusPath(p.getPspTransactionId()))));
    }

    @Test
    void zavrsenStatusSeVracaBezUpitaBanci() throws Exception {
        CardPayment p = initPending("250.00");
        stubBankStatus(p, "EXPIRED");
        stubCoreAccepts();
        query(p.getPspTransactionId()).andExpect(jsonPath("$.status").value("EXPIRED"));

        query(p.getPspTransactionId())
                .andExpect(jsonPath("$.status").value("EXPIRED"))
                .andExpect(jsonPath("$.globalTransactionId").doesNotExist());
        WireMockServers.BANK.verify(1, getRequestedFor(urlPathEqualTo(BANK_STATUS_PATH)));
    }

    @Test
    void bankaNedostupnaVracaTrenutniStatus() throws Exception {
        CardPayment p = initPending("250.00");
        WireMockServers.BANK.stubFor(get(urlPathEqualTo(BANK_STATUS_PATH)).willReturn(aResponse().withStatus(500)));

        query(p.getPspTransactionId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"));
        assertThat(repository.findStatus(p.getPspTransactionId())).contains(CardPaymentStatus.PENDING);
    }

    @Test
    void nepoznatoPlacanjeJe404() throws Exception {
        query(UUID.randomUUID())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Plaćanje nije pronađeno"));
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/card/api/payments/nije-uuid").header(InternalTokenFilter.HEADER, TOKEN))
                .andExpect(status().isBadRequest());
    }

    private ResultActions query(UUID pspTransactionId) throws Exception {
        return mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get("/card/api/payments/{id}", pspTransactionId).header(InternalTokenFilter.HEADER, TOKEN));
    }
}
