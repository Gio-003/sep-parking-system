package com.example.parking_backend.payment;

import com.example.parking_backend.order.OrderStatus;
import com.example.parking_backend.order.ParkingOrder;
import com.example.parking_backend.session.ExtensionPendingTimeout;
import com.example.parking_backend.session.ExtensionStatus;
import com.example.parking_backend.session.ParkingSession;
import com.example.parking_backend.session.ParkingSessionRepository;
import com.example.parking_backend.session.SessionExpiryService;
import com.example.parking_backend.session.SessionExtensionRepository;
import com.example.parking_backend.session.SessionStatusHistory;
import com.example.parking_backend.session.SessionStatusHistoryRepository;
import com.example.parking_backend.support.ApiTestBase;
import com.example.parking_backend.support.WireMockServers;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Refundacija REFUND_PENDING porudžbina: job ka PSP-u, webhook i ponavljanje. */
class RefundApiTest extends ApiTestBase {

    @Autowired
    private RefundService refunds;
    @Autowired
    private ParkingSessionRepository sessions;
    @Autowired
    private SessionExtensionRepository extensions;
    @Autowired
    private SessionExpiryService expiry;
    @Autowired
    private ExtensionPendingTimeout timeout;
    @Autowired
    private SessionStatusHistoryRepository history;

    @Test
    void kasniSuccessPosleRokaLanacDoRefunded() throws Exception {
        Late late = lateExtension("BG540AA");
        stubPspRefund(order(late.merchantOrderId), 200, "REFUNDED");

        refunds.retryPending();

        ParkingOrder closed = order(late.merchantOrderId);
        assertThat(closed.getStatus()).isEqualTo(OrderStatus.REFUNDED);
        assertThat(extensions.findByMerchantOrderId(late.merchantOrderId).orElseThrow().getStatus())
                .isEqualTo(ExtensionStatus.REFUNDED);
        List<SessionStatusHistory> rows = history.findBySessionIdOrderByIdAsc(late.sessionId);
        assertThat(rows).anyMatch(h -> h.getExtension() != null
                && h.getExtension().getId().equals(
                        extensions.findByMerchantOrderId(late.merchantOrderId).orElseThrow().getId())
                && h.getReason() != null && h.getReason().startsWith("Refundacija"));
        WireMockServers.PSP.verify(1, postRequestedFor(
                urlPathEqualTo(PSP_TX_PATH + "/" + closed.getPspTransactionId() + "/refund")));
    }

    @Test
    void webhookRefundedZatvaraIPonovljenNemaEfekta() throws Exception {
        Late late = lateExtension("BG541AA");
        stubPspRefund(order(late.merchantOrderId), 202, "REFUND_PENDING");
        refunds.retryPending();
        assertThat(order(late.merchantOrderId).getStatus()).isEqualTo(OrderStatus.REFUND_PENDING);

        webhookFor(late.merchantOrderId, "REFUNDED").andExpect(status().isOk());
        webhookFor(late.merchantOrderId, "REFUNDED").andExpect(status().isOk());

        assertThat(order(late.merchantOrderId).getStatus()).isEqualTo(OrderStatus.REFUNDED);
        assertThat(extensions.findByMerchantOrderId(late.merchantOrderId).orElseThrow().getStatus())
                .isEqualTo(ExtensionStatus.REFUNDED);
        long refundRows = history.findBySessionIdOrderByIdAsc(late.sessionId).stream()
                .filter(h -> h.getReason() != null && h.getReason().startsWith("Refundacija"))
                .count();
        assertThat(refundRows).isEqualTo(1);
    }

    @Test
    void pspDolePaGoreZavrsavaRefundaciju() throws Exception {
        Late late = lateExtension("BG542AA");
        ParkingOrder pending = order(late.merchantOrderId);
        stubPspRefundUnavailable(pending);

        refunds.retryPending();
        assertThat(order(late.merchantOrderId).getStatus()).isEqualTo(OrderStatus.REFUND_PENDING);

        WireMockServers.PSP.resetAll();
        stubPspRefund(pending, 200, "REFUNDED");
        refunds.retryPending();

        assertThat(order(late.merchantOrderId).getStatus()).isEqualTo(OrderStatus.REFUNDED);
        assertThat(extensions.findByMerchantOrderId(late.merchantOrderId).orElseThrow().getStatus())
                .isEqualTo(ExtensionStatus.REFUNDED);
        WireMockServers.PSP.verify(1, postRequestedFor(
                urlPathEqualTo(PSP_TX_PATH + "/" + pending.getPspTransactionId() + "/refund")));
    }

    @Test
    void prvaKupovinaRefundPendingZatvaraJob() throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, "BG543AA");
        String first = pendingOrder(token, vehicle, "Z1", 30, "60.00");
        String second = pendingOrder(token, vehicle, "Z2", 60, "90.00");
        webhookFor(first, "SUCCESS").andExpect(status().isOk());
        webhookFor(second, "SUCCESS").andExpect(status().isOk());
        assertThat(order(second).getStatus()).isEqualTo(OrderStatus.REFUND_PENDING);

        stubPspRefund(order(second), 200, "REFUNDED");
        refunds.retryPending();

        assertThat(order(second).getStatus()).isEqualTo(OrderStatus.REFUNDED);
        assertThat(order(first).getStatus()).isEqualTo(OrderStatus.PAID);
    }

    private Late lateExtension(String registration) throws Exception {
        String email = "ref-" + UUID.randomUUID() + "@example.com";
        String token = register(email);
        long vehicle = addVehicle(token, registration);
        webhookFor(pendingOrder(token, vehicle, "Z2", 60, "90.00"), "SUCCESS").andExpect(status().isOk());
        ParkingSession session = sessions.findAll().stream()
                .filter(s -> s.getVehicle().getId().equals(vehicle)).findFirst().orElseThrow();

        clock.advance(Duration.ofMinutes(50));
        stubPspInitCreated();
        String body = mockMvc.perform(post("/api/sessions/" + session.getId() + "/extensions")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"durationMinutes\":30,\"expectedAmount\":45.00}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String merchantOrderId = JsonPath.read(body, "$.merchantOrderId");
        WireMockServers.PSP.resetAll();
        stubPspStatus(order(merchantOrderId), "SUCCESS");

        clock.advance(Duration.ofMinutes(21));
        expiry.expireDue();
        timeout.closeStale();

        assertThat(order(merchantOrderId).getStatus()).isEqualTo(OrderStatus.REFUND_PENDING);
        assertThat(extensions.findByMerchantOrderId(merchantOrderId).orElseThrow().getStatus())
                .isEqualTo(ExtensionStatus.REFUND_PENDING);
        WireMockServers.PSP.resetAll();
        return new Late(session.getId(), merchantOrderId);
    }

    private record Late(long sessionId, String merchantOrderId) {
    }
}
