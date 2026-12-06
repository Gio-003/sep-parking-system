package com.example.psp_backend.payment.webhook;

import com.example.psp_backend.common.util.TokenUtils;
import com.example.psp_backend.model.Client;
import com.example.psp_backend.model.Role;
import com.example.psp_backend.model.UserAccount;
import com.example.psp_backend.repository.ClientRepository;
import com.example.psp_backend.repository.UserAccountRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static com.example.psp_backend.payment.support.DashboardUsers.bearer;
import static com.example.psp_backend.payment.support.DashboardUsers.save;
import static com.example.psp_backend.payment.support.TestClients.client;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class ClientWebhookApiTest {

    private static final String URL = "http://localhost:8085/api/payments/webhook";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ClientRepository clients;
    @Autowired
    private UserAccountRepository users;
    @Autowired
    private ClientWebhookRepository webhooks;
    @Autowired
    private WebhookSecretCipher cipher;
    @Autowired
    private TokenUtils tokens;

    private Client parking;
    private String parkingToken;
    private String otherToken;
    private String adminToken;

    @BeforeEach
    void setUp() {
        parking = clients.save(client("MRC-parking"));
        Client other = clients.save(client("MRC-other"));
        parkingToken = bearer(tokens, save(users, "parking-user", Role.CLIENT, parking));
        otherToken = bearer(tokens, save(users, "other-user", Role.CLIENT, other));
        adminToken = bearer(tokens, save(users, "admin-user", Role.SUPER_ADMIN, null));
    }

    @AfterEach
    void tearDown() {
        webhooks.deleteAll();
        users.deleteAll(users.findAll().stream().filter(u -> u.getUsername().endsWith("-user")).toList());
        clients.deleteAll(clients.findAll().stream().filter(c -> c.getMerchantId().startsWith("MRC-")).toList());
    }

    private static MockHttpServletRequestBuilder as(String token, MockHttpServletRequestBuilder request) {
        return request.header("Authorization", token);
    }

    private static MockHttpServletRequestBuilder putUrl(String url) {
        return put("/api/client/webhook").contentType(MediaType.APPLICATION_JSON)
                .content("{\"url\":\"" + url + "\"}");
    }

    @Test
    void bezPodesavanjaGetVracaPrazno() throws Exception {
        mvc.perform(as(parkingToken, get("/api/client/webhook")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value(nullValue()))
                .andExpect(jsonPath("$.secretConfigured").value(false));
    }

    @Test
    void postavljanjeUrlaIPonovnoPostavljanje() throws Exception {
        mvc.perform(as(parkingToken, putUrl(URL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value(URL))
                .andExpect(jsonPath("$.secretConfigured").value(false));
        mvc.perform(as(parkingToken, putUrl("https://parking.example.com/hook")))
                .andExpect(status().isOk());

        assertThat(webhooks.findByClientId(parking.getId()).orElseThrow().getUrl())
                .isEqualTo("https://parking.example.com/hook");
        assertThat(webhooks.count()).isEqualTo(1);
        mvc.perform(as(otherToken, get("/api/client/webhook")))
                .andExpect(jsonPath("$.url").value(nullValue()));
    }

    @Test
    void neispravanUrlDaje400() throws Exception {
        for (String bad : new String[]{"ftp://parking/hook", "/api/payments/webhook", "parking:8085/hook",
                "http://user:pass@parking/hook", "http://parking/hook#x", "javascript:alert(1)",
                "http://parking/" + "a".repeat(500), "http:///bez-hosta", "http://ima razmak/"}) {
            mvc.perform(as(parkingToken, putUrl(bad))).andExpect(status().isBadRequest());
        }
        mvc.perform(as(parkingToken, put("/api/client/webhook").contentType(MediaType.APPLICATION_JSON)
                        .content("{}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("url"));
        assertThat(webhooks.count()).isZero();
    }

    @Test
    void rotacijaTajneVracaJeJednomICuvaSifrovanu(CapturedOutput output) throws Exception {
        String response = mvc.perform(as(parkingToken, post("/api/client/webhook/secret")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
        String secret = JsonPath.read(response, "$.secret");
        assertThat(secret).startsWith("whsec_").hasSize(6 + 43);

        ClientWebhook stored = webhooks.findByClientId(parking.getId()).orElseThrow();
        assertThat(stored.getSecretEnc()).doesNotContain(secret.substring(6));
        assertThat(cipher.decrypt(stored.getSecretEnc(), parking.getId())).isEqualTo(secret);
        assertThat(stored.getRotatedAt()).isNotNull();
        assertThat(stored.getUrl()).isNull();

        String second = JsonPath.read(mvc.perform(as(parkingToken, post("/api/client/webhook/secret")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.secret");
        assertThat(second).isNotEqualTo(secret);
        assertThat(cipher.decrypt(webhooks.findByClientId(parking.getId()).orElseThrow().getSecretEnc(),
                parking.getId())).isEqualTo(second);

        mvc.perform(as(parkingToken, get("/api/client/webhook")))
                .andExpect(jsonPath("$.secretConfigured").value(true))
                .andExpect(jsonPath("$.secret").doesNotExist());
        assertThat(output.getAll()).doesNotContain(secret).doesNotContain(second)
                .contains("Webhook tajna rotirana (merchantId=MRC-parking");
    }

    @Test
    void adminINeprijavljeniNemajuPristup() throws Exception {
        mvc.perform(as(adminToken, putUrl(URL))).andExpect(status().isForbidden());
        mvc.perform(as(adminToken, post("/api/client/webhook/secret"))).andExpect(status().isForbidden());
        mvc.perform(putUrl(URL)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/client/webhook/secret")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/client/webhook")).andExpect(status().isUnauthorized());
        assertThat(webhooks.count()).isZero();
    }
}
