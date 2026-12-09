package com.example.psp_backend.payment.method;

import com.example.psp_backend.common.util.TokenUtils;
import com.example.psp_backend.model.Client;
import com.example.psp_backend.model.ClientPaymentMethod;
import com.example.psp_backend.model.Role;
import com.example.psp_backend.repository.ClientPaymentMethodRepository;
import com.example.psp_backend.repository.ClientRepository;
import com.example.psp_backend.repository.PaymentMethodRepository;
import com.example.psp_backend.repository.UserAccountRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static com.example.psp_backend.payment.support.DashboardUsers.bearer;
import static com.example.psp_backend.payment.support.DashboardUsers.save;
import static com.example.psp_backend.payment.support.TestClients.client;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AdminCardConfigApiTest {

    private static final String PATH = "/api/admin/clients/{merchantId}/payment-methods/CARD/config";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ClientRepository clients;
    @Autowired
    private PaymentMethodRepository methods;
    @Autowired
    private ClientPaymentMethodRepository clientMethods;
    @Autowired
    private UserAccountRepository users;
    @Autowired
    private PaymentMethodConfigService service;
    @Autowired
    private TokenUtils tokens;

    private Client parking;
    private String adminToken;
    private String clientToken;

    @BeforeEach
    void setUp() {
        parking = clients.save(client("MRC-parking"));
        clients.save(client("MRC-bez-kartice"));
        clientMethods.save(ClientPaymentMethod.builder()
                .client(parking).paymentMethod(methods.findByCode("CARD").orElseThrow()).active(true).build());
        adminToken = bearer(tokens, save(users, "admin-user", Role.SUPER_ADMIN, null));
        clientToken = bearer(tokens, save(users, "parking-user", Role.CLIENT, parking));
    }

    @AfterEach
    void tearDown() {
        clientMethods.deleteAll();
        users.deleteAll(users.findAll().stream().filter(u -> u.getUsername().endsWith("-user")).toList());
        clients.deleteAll(clients.findAll().stream().filter(c -> c.getMerchantId().startsWith("MRC-")).toList());
    }

    private static MockHttpServletRequestBuilder putConfig(String token, String merchantId, String body) {
        return put(PATH, merchantId).header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void adminPodesavaICitaCardKonfiguraciju() throws Exception {
        assertThat(service.findConfig(parking.getId(), "CARD")).isEmpty();
        mvc.perform(get(PATH, "MRC-parking").header("Authorization", adminToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("CARD podešavanja nisu uneta"));

        mvc.perform(putConfig(adminToken, "MRC-parking", "{\"acquirerMerchantId\":\"BANK-MRC-PARKING-01\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.acquirerMerchantId").value("BANK-MRC-PARKING-01"));

        mvc.perform(get(PATH, "MRC-parking").header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.acquirerMerchantId").value("BANK-MRC-PARKING-01"));
        assertThat(clientMethods.findByClientIdAndPaymentMethodCode(parking.getId(), "CARD").orElseThrow()
                .getConfigJson()).isEqualTo("{\"acquirerMerchantId\":\"BANK-MRC-PARKING-01\"}");
        assertThat(service.findConfig(parking.getId(), "CARD"))
                .contains(new AcquirerMethodConfig("BANK-MRC-PARKING-01"));

        mvc.perform(putConfig(adminToken, "MRC-parking", "{\"acquirerMerchantId\":\"BANK-2\"}"))
                .andExpect(status().isOk());
        assertThat(service.findConfig(parking.getId(), "CARD")).contains(new AcquirerMethodConfig("BANK-2"));
    }

    @Test
    void neispravnaVrednostDaje400() throws Exception {
        for (String body : new String[]{"{}", "{\"acquirerMerchantId\":\"\"}",
                "{\"acquirerMerchantId\":\"ima razmak\"}", "{\"acquirerMerchantId\":\"" + "A".repeat(65) + "\"}",
                "{\"acquirerMerchantId\":\"x\\\"}\"}"}) {
            mvc.perform(putConfig(adminToken, "MRC-parking", body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("acquirerMerchantId"));
        }
        assertThat(service.findConfig(parking.getId(), "CARD")).isEmpty();
    }

    @Test
    void nepoznatKlijentIliBezPretplateDaje404() throws Exception {
        mvc.perform(putConfig(adminToken, "MRC-nema", "{\"acquirerMerchantId\":\"B-1\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Klijent ne postoji"));
        mvc.perform(putConfig(adminToken, "MRC-bez-kartice", "{\"acquirerMerchantId\":\"B-1\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Klijent nije pretplaćen na CARD"));
    }

    @Test
    void klijentINeprijavljeniNemajuPristup() throws Exception {
        mvc.perform(putConfig(clientToken, "MRC-parking", "{\"acquirerMerchantId\":\"B-1\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(get(PATH, "MRC-parking").header("Authorization", clientToken))
                .andExpect(status().isForbidden());
        mvc.perform(put(PATH, "MRC-parking").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"acquirerMerchantId\":\"B-1\"}"))
                .andExpect(status().isUnauthorized());
        assertThat(service.findConfig(parking.getId(), "CARD")).isEmpty();
    }

    @Test
    void neispravanJsonUBaziSeZanemaruje() {
        ClientPaymentMethod cpm = clientMethods.findByClientIdAndPaymentMethodCode(parking.getId(), "CARD")
                .orElseThrow();
        for (String broken : new String[]{"nije json", "{\"acquirerMerchantId\":\"\"}", "{}", "  "}) {
            cpm.setConfigJson(broken);
            clientMethods.save(cpm);
            assertThat(service.findConfig(parking.getId(), "CARD")).isEmpty();
        }
    }
}
