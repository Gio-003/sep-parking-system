package com.example.parking_backend.session;

import com.example.parking_backend.order.ParkingOrder;
import com.example.parking_backend.support.ApiTestBase;
import com.example.parking_backend.support.WireMockServers;
import com.github.tomakehurst.wiremock.client.WireMock;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;

import java.time.Duration;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SessionApiTest extends ApiTestBase {

    /** GLOBAL_TRANSACTION_ID iz Webhooks.event */
    private static final String GTID = "9d2e5f1a-0000-4000-8000-000000000001";

    @Autowired
    private SessionExpiryService expiry;
    @Autowired
    private ParkingSessionRepository sessions;

    @Test
    void aktivnaSesijaImaPreostaloVremeIPosleIstekaOstajeUIstoriji() throws Exception {
        String email = "istek-" + UUID.randomUUID() + "@example.com";
        String token = register(email);
        long vehicle = addVehicle(token, "BG400AA");
        webhookFor(pendingOrder(token, vehicle, "Z2", 60, "90.00"), "SUCCESS").andExpect(status().isOk());

        clock.advance(Duration.ofMinutes(30));
        mockMvc.perform(get("/api/sessions/active").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(jsonPath("$[0].registration").value("BG 400-AA"))
                .andExpect(jsonPath("$[0].remainingSeconds").value(1800));

        clock.advance(Duration.ofMinutes(31));
        token = login(email); // token važi 60 min
        expiry.expireDue();

        assertThat(sessions.findAll()).filteredOn(s -> s.getVehicle().getId().equals(vehicle))
                .extracting(ParkingSession::getStatus).containsExactly(SessionStatus.EXPIRED);
        mockMvc.perform(get("/api/sessions/active").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(get("/api/sessions").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(jsonPath("$[0].status").value("EXPIRED"))
                .andExpect(jsonPath("$[0].amountPaid").value(90.00));
    }

    private long paidSession(String token, String registration) throws Exception {
        long vehicle = addVehicle(token, registration);
        webhookFor(pendingOrder(token, vehicle, "Z1", 30, "60.00"), "SUCCESS").andExpect(status().isOk());
        return sessions.findAll().stream().filter(s -> s.getVehicle().getId().equals(vehicle))
                .findFirst().orElseThrow().getId();
    }

    @Test
    void detaljiSesijeSadrzeUplatuIIdentifikatoreTransakcije() throws Exception {
        String token = newUser();
        long id = paidSession(token, "BG401AA");

        mockMvc.perform(get("/api/sessions/" + id).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.session.status").value("ACTIVE"))
                .andExpect(jsonPath("$.payments.length()").value(1))
                .andExpect(jsonPath("$.payments[0].status").value("PAID"))
                .andExpect(jsonPath("$.payments[0].paymentMethod").value("CARD"))
                .andExpect(jsonPath("$.payments[0].globalTransactionId").value(GTID))
                .andExpect(jsonPath("$.history[0].toStatus").value("ACTIVE"));
        mockMvc.perform(get("/api/sessions/" + id).header(HttpHeaders.AUTHORIZATION, bearer(newUser())))
                .andExpect(status().isNotFound());
    }

    @Test
    void placanjeSeProveravaKodPspaPoGlobalTransactionId() throws Exception {
        String token = newUser();
        long id = paidSession(token, "BG402AA");
        ParkingOrder paid = orders.findAll().stream()
                .filter(o -> o.getSession() != null && o.getSession().getId().equals(id)).findFirst().orElseThrow();
        stubPspByGtid(paid, "60.00");

        mockMvc.perform(get("/api/sessions/" + id + "/payment-check").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pspStatus").value("SUCCESS"))
                .andExpect(jsonPath("$.confirmed").value(true));

        WireMockServers.PSP.resetAll();
        stubPspByGtid(paid, "1.00"); // PSP javlja drugi iznos
        mockMvc.perform(get("/api/sessions/" + id + "/payment-check").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(jsonPath("$.confirmed").value(false));
    }


    private void stubPspByGtid(ParkingOrder o, String amount) {
        WireMockServers.PSP.stubFor(WireMock.get(urlPathEqualTo(PSP_TX_PATH))
                .withQueryParam("globalTransactionId", WireMock.equalTo(GTID))
                .willReturn(WireMock.okJson("""
                        {"pspTransactionId":"%s","merchantOrderId":"%s","status":"SUCCESS","amount":%s,
                         "currency":"RSD","paymentMethod":"CARD","globalTransactionId":"%s"}"""
                        .formatted(o.getPspTransactionId(), o.getMerchantOrderId(), amount, GTID))));
    }
}
