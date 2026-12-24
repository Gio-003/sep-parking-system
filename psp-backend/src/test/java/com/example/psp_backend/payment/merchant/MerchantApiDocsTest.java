package com.example.psp_backend.payment.merchant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class MerchantApiDocsTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void swaggerZaApiV1TraziMerchantIdIApiKljuc() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.securitySchemes.merchantId.name").value("X-Merchant-Id"))
                .andExpect(jsonPath("$.components.securitySchemes.merchantApiKey.name").value("X-Api-Key"))
                .andExpect(jsonPath("$.paths['/api/v1/transactions'].post.security[0].merchantId").exists())
                .andExpect(jsonPath("$.paths['/api/v1/transactions'].post.security[0].merchantApiKey").exists())
                .andExpect(jsonPath("$.paths['/api/v1/transactions'].get.security[*]", org.hamcrest.Matchers.hasSize(1)));
    }
}
