package com.example.parking_backend.auth;

import com.example.parking_backend.support.ApiTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthApiTest extends ApiTestBase {

    private ResultActions login(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)));
    }

    @Test
    void istiEmailNeMozeDvaput() throws Exception {
        String email = "auth-" + UUID.randomUUID() + "@example.com";
        register(email);

        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"fullName\":\"Ana Anić\",\"password\":\"Lozinka123\"}"
                                .formatted(email.toUpperCase())))
                .andExpect(status().isConflict());
    }

    @Test
    void pogresnaLozinkaINepostojeciNalogDajuIstuPoruku() throws Exception {
        String email = "auth-" + UUID.randomUUID() + "@example.com";
        register(email);

        login(email, "Pogresna123").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value(AuthService.BAD_CREDENTIALS));
        login("nema-" + email, PASSWORD).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value(AuthService.BAD_CREDENTIALS));
        login(email, PASSWORD).andExpect(status().isOk());
    }

    @Test
    void posle5NeuspelihPrijavaNalogJePrivremenoBlokiran() throws Exception {
        String email = "auth-" + UUID.randomUUID() + "@example.com";
        register(email);
        for (int i = 0; i < 5; i++) {
            login(email, "Pogresna123").andExpect(status().isUnauthorized());
        }

        login(email, PASSWORD).andExpect(status().isTooManyRequests());
        clock.advance(java.time.Duration.ofMinutes(2));
        login(email, PASSWORD).andExpect(status().isOk()); // uspešna prijava briše i brojač po IP-u
    }

    @Test
    void zasticeniPodaciTrazeIspravanToken() throws Exception {
        mockMvc.perform(get("/api/vehicles")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/vehicles").header(HttpHeaders.AUTHORIZATION, "Bearer nije.ispravan.token"))
                .andExpect(status().isUnauthorized());
    }
}
