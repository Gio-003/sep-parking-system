package com.example.qr_plugin.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Filter je registrovan samo za /qr/api/**; povratak kupca ga ne prolazi. */
@SpringBootTest
@AutoConfigureMockMvc
class InternalTokenRoutingTest {

    private static final String TOKEN = "test-internal-token-0123456789abcdef0123";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void apiBezTokenaVraca401() throws Exception {
        mockMvc.perform(post("/qr/api/payments"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(get("/qr/api/payments/123"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void apiSaIspravnimTokenomProlaziFilter() throws Exception {
        // nepoznato plaćanje: 404 od kontrolera, ne 401 od filtera
        mockMvc.perform(get("/qr/api/payments/" + java.util.UUID.randomUUID())
                        .header(InternalTokenFilter.HEADER, TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Plaćanje nije pronađeno"));
    }

    @Test
    void povratakKupcaNeTraziToken() throws Exception {
        // nepoznat paymentId: 404 od kontrolera, ne 401 od filtera
        mockMvc.perform(get("/qr/return")).andExpect(status().isNotFound());
    }
}
