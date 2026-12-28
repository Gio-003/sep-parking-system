package com.example.parking_backend.order;

import com.example.parking_backend.support.ApiTestBase;
import com.example.parking_backend.support.WireMockServers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Webhook kasni ili ne stiže: parking sam pita PSP (docs/parking-psp-api.md, odeljak 4). */
class OrderStatusSyncTest extends ApiTestBase {

    @Autowired
    private OrderStatusSync sync;

    @Test
    void stranicaRezultataPosleMinutaPitaPspIAktiviraSesiju() throws Exception {
        String token = newUser();
        String id = pendingOrder(token, addVehicle(token, "BG300AA"), "Z1", 30, "60.00");
        stubPspStatus(order(id), "SUCCESS");

        getOrder(token, id).andExpect(jsonPath("$.status").value("PENDING")); // pre 1 min: samo baza
        WireMockServers.PSP.verify(0, getRequestedFor(urlPathEqualTo(PSP_TX_PATH)));

        clock.advance(Duration.ofSeconds(90));
        getOrder(token, id).andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.sessionId").isNumber());
        WireMockServers.PSP.verify(1, getRequestedFor(urlPathEqualTo(PSP_TX_PATH)));
    }

    @Test
    void reconcilerZavrsavaPorudzbinuBezWebhooka() throws Exception {
        String token = newUser();
        String id = pendingOrder(token, addVehicle(token, "BG302AA"), "Z1", 30, "60.00");
        stubPspStatus(order(id), "EXPIRED");
        clock.advance(Duration.ofMinutes(5));

        sync.reconcile();

        assertThat(order(id).getStatus()).isEqualTo(OrderStatus.EXPIRED);
    }

    @Test
    void porudzbinaKojuPspNeZnaPosle30MinJeNeuspela() throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, "BG304AA");
        stubPspInit(aResponse().withStatus(503));
        postOrder(token, zoneId("Z1"), vehicle, 30, "60.00").andExpect(status().isServiceUnavailable());
        String id = orders.findAll().stream().filter(o -> o.getVehicle().getId().equals(vehicle))
                .findFirst().orElseThrow().getMerchantOrderId();
        WireMockServers.PSP.stubFor(get(urlPathEqualTo(PSP_TX_PATH)).willReturn(aResponse().withStatus(404)));

        clock.advance(Duration.ofMinutes(5));
        sync.reconcile();
        assertThat(order(id).getStatus()).isEqualTo(OrderStatus.CREATED);

        clock.advance(Duration.ofMinutes(30));
        sync.reconcile();
        assertThat(order(id).getStatus()).isEqualTo(OrderStatus.FAILED);
    }

    @Test
    void refundPendingPrihvataRefundedIzUpitaStatusa() throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, "BG306AA");
        String first = pendingOrder(token, vehicle, "Z1", 30, "60.00");
        String second = pendingOrder(token, vehicle, "Z2", 60, "90.00");
        webhookFor(first, "SUCCESS").andExpect(status().isOk());
        webhookFor(second, "SUCCESS").andExpect(status().isOk());
        assertThat(order(second).getStatus()).isEqualTo(OrderStatus.REFUND_PENDING);

        stubPspStatus(order(second), "REFUNDED");
        clock.advance(Duration.ofMinutes(2));
        sync.reconcile();

        assertThat(order(second).getStatus()).isEqualTo(OrderStatus.REFUNDED);
    }

    @Test
    void refundPendingPrihvataRefundPendingIzUpitaStatusa() throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, "BG307AA");
        String first = pendingOrder(token, vehicle, "Z1", 30, "60.00");
        String second = pendingOrder(token, vehicle, "Z2", 60, "90.00");
        webhookFor(first, "SUCCESS").andExpect(status().isOk());
        webhookFor(second, "SUCCESS").andExpect(status().isOk());

        stubPspStatus(order(second), "REFUND_PENDING");
        clock.advance(Duration.ofMinutes(2));
        sync.reconcile();

        assertThat(order(second).getStatus()).isEqualTo(OrderStatus.REFUND_PENDING);
    }

    @Test
    void porudzbinaStarijaOd24hSeViseNeProveravaSama() throws Exception {
        String token = newUser();
        String id = pendingOrder(token, addVehicle(token, "BG305AA"), "Z1", 30, "60.00");
        stubPspStatus(order(id), "REDIRECTED");
        clock.advance(Duration.ofHours(25));

        sync.reconcile();

        WireMockServers.PSP.verify(0, getRequestedFor(urlPathEqualTo(PSP_TX_PATH)));
    }
}
