package com.example.parking_backend.order;

import com.example.parking_backend.support.ApiTestBase;
import com.example.parking_backend.support.WireMockServers;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OrderApiTest extends ApiTestBase {

    private ParkingOrder onlyOrderOf(long vehicleId) {
        return orders.findAll().stream().filter(o -> o.getVehicle().getId().equals(vehicleId)).findFirst().orElseThrow();
    }

    @Test
    void porudzbinaSeCuvaPaPokreceTransakcijaKodPspa() throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, "BG100AA");
        stubPspInitCreated();

        String body = postOrder(token, zoneId("Z1"), vehicle, 60, "120.00")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.paymentPageUrl").value(containsString("http://localhost:4202/checkout/")))
                .andReturn().getResponse().getContentAsString();
        String merchantOrderId = JsonPath.read(body, "$.merchantOrderId");

        assertThat(merchantOrderId).matches("ORD-2026-[2-9A-HJ-NP-Z]{12}");
        WireMockServers.PSP.verify(1, postRequestedFor(urlPathEqualTo(PSP_TX_PATH))
                .withHeader("X-Merchant-Id", equalTo("MRC-test00000000000"))
                .withHeader("X-Api-Key", equalTo("test-api-key-0123456789"))
                .withRequestBody(equalToJson("""
                        {"merchantOrderId":"%s","amount":120.00,"currency":"RSD",
                         "merchantTimestamp":"2026-12-02T10:00:00Z"}""".formatted(merchantOrderId))));
        assertThat(order(merchantOrderId).getPspTransactionId()).isNotNull();
    }

    @Test
    void iznosRacunaServerIPromenjenaCenaSeOdbija() throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, "BG101AA");
        stubPspInitCreated();

        postOrder(token, zoneId("Z1"), vehicle, 60, "1.00")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("nova cena je 120.00 RSD")));
        postOrder(token, zoneId("Z1"), vehicle, 90, "180.00").andExpect(status().isUnprocessableContent());
        WireMockServers.PSP.verify(0, postRequestedFor(urlPathEqualTo(PSP_TX_PATH)));
    }

    @Test
    void tudjeVoziloITudjaPorudzbinaNisuDostupni() throws Exception {
        String ana = newUser();
        long anin = addVehicle(ana, "BG104AA");
        String id = pendingOrder(ana, anin, "Z1", 30, "60.00");
        String marko = newUser();

        postOrder(marko, zoneId("Z1"), anin, 30, "60.00").andExpect(status().isNotFound());
        getOrder(marko, id).andExpect(status().isNotFound());
    }

    @Test
    void dupliKlikVracaIstuPorudzbinu() throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, "BG105AA");
        stubPspInitCreated();

        String first = postOrder(token, zoneId("Z2"), vehicle, 60, "90.00").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        postOrder(token, zoneId("Z2"), vehicle, 60, "90.00").andExpect(status().isOk())
                .andExpect(jsonPath("$.merchantOrderId").value((String) JsonPath.read(first, "$.merchantOrderId")));

        WireMockServers.PSP.verify(1, postRequestedFor(urlPathEqualTo(PSP_TX_PATH)));
    }

    @Test
    void pspNedostupanPonovljenZahtevSaljeIstiId() throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, "BG106AA");
        stubPspInit(aResponse().withStatus(503));

        postOrder(token, zoneId("Z1"), vehicle, 30, "60.00").andExpect(status().isServiceUnavailable());
        ParkingOrder created = onlyOrderOf(vehicle);
        assertThat(created.getStatus()).isEqualTo(OrderStatus.CREATED);

        WireMockServers.PSP.resetAll();
        stubPspInitCreated();
        postOrder(token, zoneId("Z1"), vehicle, 30, "60.00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"));
        WireMockServers.PSP.verify(1, postRequestedFor(urlPathEqualTo(PSP_TX_PATH))
                .withRequestBody(matchingJsonPath("$.merchantOrderId", equalTo(created.getMerchantOrderId()))));
    }

    @Test
    void pspOdbioZahtevPorudzbinaJeNeuspela() throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, "BG107AA");
        stubPspInit(aResponse().withStatus(409));

        postOrder(token, zoneId("Z1"), vehicle, 30, "60.00").andExpect(status().isBadGateway());

        assertThat(onlyOrderOf(vehicle).getStatus()).isEqualTo(OrderStatus.FAILED);
    }
}
