package com.example.psp_backend.payment.webhook;

import com.example.psp_backend.common.util.TokenUtils;
import com.example.psp_backend.model.Client;
import com.example.psp_backend.model.Role;
import com.example.psp_backend.repository.ClientRepository;
import com.example.psp_backend.repository.UserAccountRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static com.example.psp_backend.payment.support.DashboardUsers.bearer;
import static com.example.psp_backend.payment.support.DashboardUsers.save;
import static com.example.psp_backend.payment.support.TestClients.client;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Bez PSP_WEBHOOK_KEY aplikacija se pokreće; URL može da se postavi, tajna ne (503). */
@SpringBootTest(properties = "psp.webhook.key=")
@AutoConfigureMockMvc
class WebhookWithoutKeyTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ClientRepository clients;
    @Autowired
    private UserAccountRepository users;
    @Autowired
    private TokenUtils tokens;

    @Test
    void bezKljucaRotacijaDaje503() throws Exception {
        Client parking = clients.save(client("MRC-nokey"));
        String token = bearer(tokens, save(users, "nokey-user", Role.CLIENT, parking));

        mvc.perform(put("/api/client/webhook").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"url\":\"http://localhost:8085/hook\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/client/webhook/secret").header("Authorization", token))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value(
                        "Webhook tajne trenutno ne mogu da se prave (ključ nije podešen na PSP-u)"));
    }
}
