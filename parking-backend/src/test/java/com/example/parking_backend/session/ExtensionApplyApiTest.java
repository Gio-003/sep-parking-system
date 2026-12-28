package com.example.parking_backend.session;

import com.example.parking_backend.order.OrderStatus;
import com.example.parking_backend.order.ParkingOrder;
import com.example.parking_backend.support.ApiTestBase;
import com.example.parking_backend.support.Webhooks;
import com.example.parking_backend.support.WireMockServers;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Primena produženja, GRACE i slučaj 7. */
class ExtensionApplyApiTest extends ApiTestBase {

    @Autowired
    private ParkingSessionRepository sessions;
    @Autowired
    private SessionExtensionRepository extensions;
    @Autowired
    private SessionExpiryService expiry;
    @Autowired
    private ExtensionPendingTimeout timeout;

    @Test
    void istekUzPendingVodiUGraceIOstajeNaAktivnojListi() throws Exception {
        Paid paid = paidZ2("BG530AA");
        startPending(paid);
        clock.advance(Duration.ofMinutes(61));
        String token = login(paid.email);
        expiry.expireDue();

        ParkingSession session = sessions.findById(paid.sessionId).orElseThrow();
        assertThat(session.getStatus()).isEqualTo(SessionStatus.GRACE);
        mockMvc.perform(get("/api/sessions/active").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("GRACE"))
                .andExpect(jsonPath("$[0].id").value(paid.sessionId));
    }

    @Test
    void kasniSuccessPosleIstekaURokuProduzavaOdBaseEndAt() throws Exception {
        Paid paid = paidZ2("BG531AA");
        clock.advance(Duration.ofMinutes(58));
        String merchantOrderId = startPending(paid);
        Instant baseEndAt = paid.endAt;

        clock.advance(Duration.ofMinutes(3));
        expiry.expireDue();
        assertThat(sessions.findById(paid.sessionId).orElseThrow().getStatus()).isEqualTo(SessionStatus.GRACE);

        webhookFor(merchantOrderId, "SUCCESS").andExpect(status().isOk());

        ParkingSession session = sessions.findById(paid.sessionId).orElseThrow();
        assertThat(session.getStatus()).isEqualTo(SessionStatus.ACTIVE);
        assertThat(session.getEndAt()).isEqualTo(baseEndAt.plus(Duration.ofMinutes(30)));
        assertThat(extensions.findByMerchantOrderId(merchantOrderId).orElseThrow().getStatus())
                .isEqualTo(ExtensionStatus.APPLIED);
        assertThat(session.getExtensionCount()).isEqualTo(1);
    }

    @Test
    void successPosle20MinIdeURefundacijuIGracePostajeExpired() throws Exception {
        Paid paid = paidZ2("BG532AA");
        clock.advance(Duration.ofMinutes(50));
        String merchantOrderId = startPending(paid);
        stubPspStatus(order(merchantOrderId), "SUCCESS");

        clock.advance(Duration.ofMinutes(21));
        expiry.expireDue();
        timeout.closeStale();

        assertThat(extensions.findByMerchantOrderId(merchantOrderId).orElseThrow().getStatus())
                .isEqualTo(ExtensionStatus.REFUND_PENDING);
        assertThat(order(merchantOrderId).getStatus()).isEqualTo(OrderStatus.REFUND_PENDING);
        ParkingSession session = sessions.findById(paid.sessionId).orElseThrow();
        assertThat(session.getStatus()).isEqualTo(SessionStatus.EXPIRED);
        assertThat(session.getEndAt()).isEqualTo(paid.endAt);
        assertThat(session.getExtensionCount()).isZero();
    }

    @Test
    void graceBezIshodaPosle20MinPostajeExpired() throws Exception {
        Paid paid = paidZ2("BG536AA");
        clock.advance(Duration.ofMinutes(58));
        String merchantOrderId = startPending(paid);
        clock.advance(Duration.ofMinutes(3));
        expiry.expireDue();
        assertThat(sessions.findById(paid.sessionId).orElseThrow().getStatus()).isEqualTo(SessionStatus.GRACE);

        stubPspStatus(order(merchantOrderId), "REDIRECTED");
        clock.advance(Duration.ofMinutes(18));
        timeout.closeStale();

        ParkingSession session = sessions.findById(paid.sessionId).orElseThrow();
        assertThat(extensions.findByMerchantOrderId(merchantOrderId).orElseThrow().getStatus())
                .isEqualTo(ExtensionStatus.FAILED);
        assertThat(session.getStatus()).isEqualTo(SessionStatus.EXPIRED);
        assertThat(session.getEndAt()).isEqualTo(paid.endAt);
        assertThat(session.getExtensionCount()).isZero();
    }

    @Test
    void failedUGraceZatvaraSesijuINeDiraEndAt() throws Exception {
        Paid paid = paidZ2("BG533AA");
        clock.advance(Duration.ofMinutes(58));
        String merchantOrderId = startPending(paid);
        clock.advance(Duration.ofMinutes(3));
        expiry.expireDue();

        webhookFor(merchantOrderId, "FAILED").andExpect(status().isOk());

        ParkingSession session = sessions.findById(paid.sessionId).orElseThrow();
        assertThat(extensions.findByMerchantOrderId(merchantOrderId).orElseThrow().getStatus())
                .isEqualTo(ExtensionStatus.FAILED);
        assertThat(session.getStatus()).isEqualTo(SessionStatus.EXPIRED);
        assertThat(session.getEndAt()).isEqualTo(paid.endAt);
    }

    @Test
    void ponovljenEventIdNeProduzavaDrugiPut() throws Exception {
        Paid paid = paidZ2("BG534AA");
        String merchantOrderId = startPending(paid);
        ParkingOrder o = order(merchantOrderId);
        String body = Webhooks.event(UUID.randomUUID().toString(), merchantOrderId,
                o.getPspTransactionId().toString(), "SUCCESS", o.getAmount().toPlainString(), o.getCurrency());

        webhook(body).andExpect(status().isOk());
        webhook(body).andExpect(status().isOk());

        ParkingSession session = sessions.findById(paid.sessionId).orElseThrow();
        assertThat(session.getEndAt()).isEqualTo(paid.endAt.plus(Duration.ofMinutes(30)));
        assertThat(session.getExtensionCount()).isEqualTo(1);
    }

    @Test
    void promenjenEndAtSaljeProduzenjeURefundaciju() throws Exception {
        Paid paid = paidZ2("BG535AA");
        String merchantOrderId = startPending(paid);
        ParkingSession session = sessions.findById(paid.sessionId).orElseThrow();
        session.setEndAt(session.getEndAt().plus(Duration.ofMinutes(5)));
        sessions.save(session);

        webhookFor(merchantOrderId, "SUCCESS").andExpect(status().isOk());

        assertThat(extensions.findByMerchantOrderId(merchantOrderId).orElseThrow().getStatus())
                .isEqualTo(ExtensionStatus.REFUND_PENDING);
        assertThat(order(merchantOrderId).getStatus()).isEqualTo(OrderStatus.REFUND_PENDING);
        ParkingSession after = sessions.findById(paid.sessionId).orElseThrow();
        assertThat(after.getEndAt()).isEqualTo(paid.endAt.plus(Duration.ofMinutes(5)));
        assertThat(after.getExtensionCount()).isZero();
    }

    private String startPending(Paid paid) throws Exception {
        stubPspInitCreated();
        String body = mockMvc.perform(post("/api/sessions/" + paid.sessionId + "/extensions")
                        .header(HttpHeaders.AUTHORIZATION, bearer(paid.token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"durationMinutes\":30,\"expectedAmount\":45.00}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        WireMockServers.PSP.resetAll();
        return JsonPath.read(body, "$.merchantOrderId");
    }

    private Paid paidZ2(String registration) throws Exception {
        String email = "ext-" + UUID.randomUUID() + "@example.com";
        String token = register(email);
        long vehicle = addVehicle(token, registration);
        webhookFor(pendingOrder(token, vehicle, "Z2", 60, "90.00"), "SUCCESS").andExpect(status().isOk());
        ParkingSession session = sessions.findAll().stream()
                .filter(s -> s.getVehicle().getId().equals(vehicle)).findFirst().orElseThrow();
        return new Paid(email, token, session.getId(), session.getEndAt());
    }

    private record Paid(String email, String token, long sessionId, Instant endAt) {
    }
}
