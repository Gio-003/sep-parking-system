package com.example.parking_backend.vehicle;

import com.example.parking_backend.support.ApiTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class VehicleApiTest extends ApiTestBase {

    @Test
    void oznakaSeNormalizujeIIstoVoziloNeMozeDvaput() throws Exception {
        String token = newUser();

        mockMvc.perform(post("/api/vehicles").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"registration\":\"bg 123-ab\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.registration").value("BG123AB"))
                .andExpect(jsonPath("$.displayRegistration").value("BG 123-AB"));
        mockMvc.perform(post("/api/vehicles").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"registration\":\"BG123AB\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void tudjeVoziloNijeDostupno() throws Exception {
        long anin = addVehicle(newUser(), "BG111AA");

        mockMvc.perform(delete("/api/vehicles/" + anin).header(HttpHeaders.AUTHORIZATION, bearer(newUser())))
                .andExpect(status().isNotFound());
    }
}
