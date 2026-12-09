package com.example.qr_plugin.payment;

import com.example.qr_plugin.model.QrPayment;
import com.example.qr_plugin.model.QrPaymentStatus;
import com.example.qr_plugin.service.Reconciler;
import com.example.qr_plugin.support.ApiTestBase;
import com.example.qr_plugin.support.WireMockServers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;

import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tok plaćanja QR kodom kroz plugin (banka i Core su WireMock): init traži QR zahtev od banke,
 * plugin sam proverava status (banka ne šalje callback) i javlja ishod Core-u sa metodom QR.
 */
class QrPaymentFlowTest extends ApiTestBase {

    @Autowired
    private Reconciler reconciler;

    @Test
    void initTraziQrZahtevOdBankeIPonovljenInitVracaIsti() throws Exception {
        UUID pspTransactionId = UUID.randomUUID();
        stubBankCreates(201);

        postInit(initJson(pspTransactionId, "250.00")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentUrl").value(org.hamcrest.Matchers.startsWith(PAYMENT_URL_BASE)))
                .andExpect(jsonPath("$.stan").isNotEmpty());
        postInit(initJson(pspTransactionId, "250.00")).andExpect(status().isOk());

        WireMockServers.BANK.verify(1, postRequestedFor(urlPathEqualTo(BANK_CREATE_PATH))
                .withRequestBody(equalToJson(
                        "{\"merchantId\":\"BANK-MRC-PARKING-01\",\"amount\":250.00,\"currency\":\"RSD\"}",
                        true, true)));
    }

    @Test
    void nepoznatProdavacUBanciJe422() throws Exception {
        stubBankCreate(bankError(404, "Nepoznat MERCHANT_ID"));

        postInit(initJson(UUID.randomUUID(), "250.00")).andExpect(status().isUnprocessableContent());
    }

    @Test
    void proveraStatusaJavljaUplatuCoreuSaMetodomQr() throws Exception {
        QrPayment payment = initPending("250.00");
        stubCoreAccepts();

        // kupac još nije skenirao QR: ništa se ne menja
        stubBankStatus(payment, "PENDING");
        reconciler.reconcileOnce();
        assertThat(repository.findStatus(payment.getPspTransactionId())).contains(QrPaymentStatus.PENDING);

        // klijent je platio u mobilnoj aplikaciji: sledeći prolaz upisuje ishod i javlja Core-u
        stubBankStatus(payment, "RESERVED");
        reconciler.reconcileOnce();

        assertThat(repository.findStatus(payment.getPspTransactionId())).contains(QrPaymentStatus.SUCCESS);
        WireMockServers.CORE.verify(1, postRequestedFor(urlPathMatching("/api/internal/transactions/.+/status"))
                .withRequestBody(matchingJsonPath("$.method", equalTo("QR")))
                .withRequestBody(matchingJsonPath("$.status", equalTo("SUCCESS")))
                .withRequestBody(matchingJsonPath("$.globalTransactionId", equalTo(GTID.toString()))));
    }

    @Test
    void povratakKupcaProveriStatusIPreusmeriNaCore() throws Exception {
        QrPayment payment = initPending("250.00");
        stubCoreAccepts();
        stubBankStatus(payment, "EXPIRED");

        mockMvc.perform(get("/qr/return").param("paymentId", payment.getPaymentId().toString())
                        .param("status", "RESERVED")) // status iz URL-a se ne čita
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        "http://psp.test/checkout/" + payment.getPspTransactionId() + "/return"));

        assertThat(repository.findStatus(payment.getPspTransactionId())).contains(QrPaymentStatus.EXPIRED);
    }
}
