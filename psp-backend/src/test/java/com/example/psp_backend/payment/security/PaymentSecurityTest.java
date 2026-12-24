package com.example.psp_backend.payment.security;

import com.example.psp_backend.common.util.ApiKeyGenerator;
import com.example.psp_backend.model.Client;
import com.example.psp_backend.repository.ClientRepository;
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

import static com.example.psp_backend.payment.support.TestClients.client;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class PaymentSecurityTest {

    private static final String API_KEY = "parking-api-key-0123456789abcdefghijklmnop";
    private static final String PLUGIN_TOKEN = "test-card-plugin-token-0123456789abcdef";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ClientRepository clients;

    @BeforeEach
    void setUp() {
        Client parking = client("MRC-parking");
        parking.setApiKeyHash(ApiKeyGenerator.sha256(API_KEY));
        clients.save(parking);

        Client inactive = client("MRC-inactive");
        inactive.setApiKeyHash(ApiKeyGenerator.sha256(API_KEY));
        inactive.setActive(false);
        clients.save(inactive);
    }

    @AfterEach
    void tearDown() {
        clients.deleteAll();
    }

    private static MockHttpServletRequestBuilder merchant(MockHttpServletRequestBuilder request,
                                                          String merchantId, String apiKey) {
        return request.header("X-Merchant-Id", merchantId).header("X-Api-Key", apiKey);
    }

    // ---- /api/v1/** (prodavac, API ključ) ----

    @Test
    void ispravanApiKljucProlaziIDajeProdavca() throws Exception {
        mvc.perform(merchant(get("/api/v1/probe"), "MRC-parking", API_KEY))
                .andExpect(status().isOk())
                .andExpect(content().string("MRC-parking"));
    }

    @Test
    void pogresanKljucNepoznatIliNeaktivanProdavacIBezZaglavljaDajuIsti401(CapturedOutput output) throws Exception {
        for (MockHttpServletRequestBuilder request : new MockHttpServletRequestBuilder[]{
                merchant(get("/api/v1/probe"), "MRC-parking", "pogresan-kljuc-tajna-123"),
                merchant(get("/api/v1/probe"), "MRC-nepoznat", API_KEY),
                merchant(get("/api/v1/probe"), "MRC-inactive", API_KEY),
                get("/api/v1/probe").header("X-Merchant-Id", "MRC-parking"),
                get("/api/v1/probe")}) {
            mvc.perform(request)
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.status").value(401))
                    .andExpect(jsonPath("$.message").value("Neispravni pristupni podaci"));
        }
        assertThat(output).doesNotContain("pogresan-kljuc-tajna-123").doesNotContain(API_KEY);
    }

    @Test
    void merchantIdSeULoguCisti(CapturedOutput output) throws Exception {
        mvc.perform(merchant(get("/api/v1/probe"), "MRC-x<script>lazni red", API_KEY))
                .andExpect(status().isUnauthorized());

        assertThat(output).contains("merchantId=MRC-x?script?lazni?red").doesNotContain("<script>");
    }

    @Test
    void zaglavljeSaKontrolnimZnakomOdbijaFirewall() throws Exception {
        // StrictHttpFirewall odbija \r i \n u zaglavlju pre filtera, pa lažni red ne stiže do loga
        mvc.perform(merchant(get("/api/v1/probe"), "MRC-x\rlazni red", API_KEY))
                .andExpect(status().isBadRequest());
    }

    @Test
    void interniTokenNeVaziNaApiV1() throws Exception {
        mvc.perform(get("/api/v1/probe").header("X-Internal-Token", PLUGIN_TOKEN))
                .andExpect(status().isUnauthorized());
    }

    // ---- /api/internal/** (plugin, X-Internal-Token) ----

    @Test
    void ispravanInterniTokenDajeKodMetode() throws Exception {
        mvc.perform(get("/api/internal/probe").header("X-Internal-Token", PLUGIN_TOKEN))
                .andExpect(status().isOk())
                .andExpect(content().string("CARD"));
    }

    @Test
    void pogresanIliIzostavljenInterniTokenDaje401() throws Exception {
        mvc.perform(get("/api/internal/probe").header("X-Internal-Token", "pogresan-token-0123456789abcdef0123"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Neispravni pristupni podaci"));
        mvc.perform(get("/api/internal/probe"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void apiKljucProdavcaNeVaziNaInternimPutanjama() throws Exception {
        mvc.perform(merchant(get("/api/internal/probe"), "MRC-parking", API_KEY))
                .andExpect(status().isUnauthorized());
    }

    // ---- /checkout/** (javno) ----

    @Test
    void checkoutJeJavan() throws Exception {
        mvc.perform(get("/checkout/probe"))
                .andExpect(status().isOk())
                .andExpect(content().string("javno"));
    }

    // ---- greške u obliku ApiError ----

    @Test
    void businessExceptionDajeApiErrorSaPorukom() throws Exception {
        mvc.perform(merchant(get("/api/v1/probe/conflict"), "MRC-parking", API_KEY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.message").value("Porudžbina već postoji sa drugim iznosom"))
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.fieldErrors").doesNotExist());
    }

    @Test
    void neispravnoTeloDajeFieldErrors() throws Exception {
        mvc.perform(merchant(post("/api/v1/probe/amount"), "MRC-parking", API_KEY)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":-5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Neispravan zahtev"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("amount"));
    }

    @Test
    void neispravanJsonDaje400() throws Exception {
        mvc.perform(merchant(post("/api/v1/probe/amount"), "MRC-parking", API_KEY)
                        .contentType(MediaType.APPLICATION_JSON).content("{nije json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Neispravan format zahteva"));
    }

    @Test
    void neocekivanaGreskaNeOtkrivaDetalje() throws Exception {
        mvc.perform(merchant(get("/api/v1/probe/boom"), "MRC-parking", API_KEY))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("Greška na serveru"));
    }

    // ---- postojeći lanac (dashboard) radi kao pre ----

    @Test
    void postojecePutanjeIdaljeTraziJwt() throws Exception {
        mvc.perform(get("/api/admin/client"))
                .andExpect(status().isUnauthorized());
        mvc.perform(merchant(get("/api/admin/client"), "MRC-parking", API_KEY))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/whoami").header("X-Internal-Token", PLUGIN_TOKEN))
                .andExpect(status().isUnauthorized());
    }
}
