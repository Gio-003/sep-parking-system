package com.example.parking_backend.session;

import com.example.parking_backend.support.ApiTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SessionApiTest extends ApiTestBase {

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
}
