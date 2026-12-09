package com.example.acquirer_bank.controller;

import com.example.acquirer_bank.common.util.AccountNumbers;
import com.example.acquirer_bank.support.ApiTestBase;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.util.UUID;

import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Plaćanje IPS QR kodom: zahtev plugina, stranica sa QR kodom, mobilna aplikacija, status za plugin. */
class QrPaymentApiTest extends ApiTestBase {

    private UUID createQr(String amount, String currency, String stan) throws Exception {
        String body = mockMvc.perform(post("/bank/api/qr-payment-requests").contentType(MediaType.APPLICATION_JSON)
                        .content(createJson(MERCHANT_ID, amount, currency, stan, clock.instant())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentUrl").value(startsWith("http://localhost:4201/qr/")))
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.paymentId"));
    }

    private String payload(UUID paymentId) throws Exception {
        String body = mockMvc.perform(get("/bank/qr/{id}", paymentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.qrImage").value(startsWith("data:image/png;base64,")))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.payload");
    }

    private String login(String username) throws Exception {
        String body = mockMvc.perform(post("/bank/mobile/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"%s\",\"password\":\"Test1234\"}".formatted(username)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.token");
    }

    private ResultActions preview(String token, String payload) throws Exception {
        return mockMvc.perform(post("/bank/mobile/qr/preview").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"payload\":\"%s\"}".formatted(payload.replace("\"", "\\\""))));
    }

    private ResultActions pay(String token, UUID paymentId) throws Exception {
        return mockMvc.perform(post("/bank/mobile/qr/pay").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"paymentId\":\"%s\"}".formatted(paymentId)));
    }

    @Test
    void qrSePlacaSaRacunaPrijavljenogKlijentaIPluginVidiIshod() throws Exception {
        String stan = nextStan();
        UUID paymentId = createQr("10.00", "EUR", stan);
        String payload = payload(paymentId);
        String token = login("petar");

        preview(token, payload).andExpect(status().isOk())
                .andExpect(jsonPath("$.recipientName").value("Parking servis d.o.o."))
                .andExpect(jsonPath("$.amountRsd").value(1171.50))        // 10 EUR po kursu 117,15
                .andExpect(jsonPath("$.payerAccount").value(AccountNumbers.build("265", 101)));
        pay(token, paymentId).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESERVED"))
                .andExpect(jsonPath("$.globalTransactionId").isNotEmpty());

        // drugi pokušaj (dupli klik, drugi telefon) se odbija
        pay(login("jelena"), paymentId).andExpect(status().isGone());
        // plugin status saznaje upitom; banka mu ne šalje callback
        mockMvc.perform(get("/bank/api/transactions").param("merchantId", MERCHANT_ID).param("stan", stan)
                        .param("pspTimestamp", clock.instant().toString()))
                .andExpect(jsonPath("$.status").value("RESERVED"));
        verify(callbackClient, never()).send(any());
        // stranica sa QR kodom više ne prikazuje QR i vraća kupca na qr-plugin
        mockMvc.perform(get("/bank/qr/{id}", paymentId))
                .andExpect(jsonPath("$.status").value("RESERVED"))
                .andExpect(jsonPath("$.qrImage").doesNotExist())
                .andExpect(jsonPath("$.redirectUrl").value(startsWith("http://localhost:8084/qr/return?paymentId=")));
    }

    @Test
    void nedovoljnoSredstavaOdbijaPlacanje() throws Exception {
        UUID paymentId = createQr("500.00", "RSD", nextStan());   // marko ima 100 RSD

        pay(login("marko"), paymentId).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DECLINED"));
    }

    @Test
    void izmenjenIliTudjQrKodSeOdbija() throws Exception {
        UUID paymentId = createQr("100.00", "RSD", nextStan());
        String payload = payload(paymentId);
        String token = login("petar");

        preview(token, payload.replace("I:RSD100,00", "I:RSD1,00")).andExpect(status().isConflict());
        preview(token, payload.replace("C:1", "C:3")).andExpect(status().isBadRequest());
        String otherRef = "RO:" + com.example.acquirer_bank.common.ips.IpsQr.model97("999999999999");
        preview(token, payload.replaceAll("RO:\\d+", otherRef)).andExpect(status().isNotFound());
    }

    @Test
    void istekaoQrSeNeMozePlatiti() throws Exception {
        UUID paymentId = createQr("100.00", "RSD", nextStan());
        String payload = payload(paymentId);
        String token = login("petar");
        clock.advance(Duration.ofMinutes(16));

        preview(token, payload).andExpect(status().isGone());
        pay(token, paymentId).andExpect(status().isGone());
        mockMvc.perform(get("/bank/qr/{id}", paymentId)).andExpect(jsonPath("$.status").value("EXPIRED"));
    }

    @Test
    void mobilniApiTraziPrijavu() throws Exception {
        mockMvc.perform(get("/bank/mobile/account")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/bank/mobile/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"petar\",\"password\":\"pogresna\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/bank/mobile/account").header("Authorization", "Bearer " + login("petar")))
                .andExpect(jsonPath("$.fullName").value("Petar Petrović"));
    }

    @Test
    void qrZahtevSeNeMozePlatitiFormomZaKarticu() throws Exception {
        UUID paymentId = createQr("100.00", "RSD", nextStan());

        getForm(paymentId).andExpect(status().isNotFound());
    }
}
