package com.example.card_plugin.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Filter je registrovan samo za /card/api/**; callback banke i povratak kupca ga ne prolaze. */
@SpringBootTest
@AutoConfigureMockMvc
class InternalTokenRoutingTest {

    private static final String TOKEN = "test-internal-token-0123456789abcdef0123";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void apiBezTokenaVraca401() throws Exception {
        mockMvc.perform(post("/card/api/payments"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(get("/card/api/payments/123"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void apiSaIspravnimTokenomProlaziFilter() throws Exception {
        // nepoznato plaćanje: 404 od kontrolera, ne 401 od filtera
        mockMvc.perform(get("/card/api/payments/" + java.util.UUID.randomUUID())
                        .header(InternalTokenFilter.HEADER, TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Plaćanje nije pronađeno"));
    }

    @Test
    void callbackIPovratakNeTraziToken() throws Exception {
        // bez tela je 400 (validacija), ne 401: token se na callback-u ne traži
        mockMvc.perform(post("/card/callbacks/bank"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/card/return"))
                .andExpect(status().isNotFound());
    }
}
