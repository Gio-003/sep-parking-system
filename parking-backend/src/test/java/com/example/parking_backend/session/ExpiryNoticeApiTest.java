package com.example.parking_backend.session;

import com.example.parking_backend.order.ParkingOrder;
import com.example.parking_backend.support.ApiTestBase;
import com.example.parking_backend.support.Webhooks;
import com.example.parking_backend.support.WireMockServers;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Zakazivanje obaveštenja o isteku (f1): aktivacija, pomeranje posle produženja, otkazivanje
 * u GRACE/EXPIRED i jedinstvenost {@code (sessionId, endAt)}. Slanje je f2.
 */
class ExpiryNoticeApiTest extends ApiTestBase {

    @Autowired
    private ParkingSessionRepository sessions;
    @Autowired
    private SessionExpiryNoticeRepository notices;
    @Autowired
    private SessionExpiryService expiry;

    @Test
    void aktivacijaZakazujePendingPetMinutaPreKraja() throws Exception {
        Paid paid = paidZ1("BG600AA", 30, "60.00");

        List<SessionExpiryNotice> rows = notices.findBySessionIdOrderByIdAsc(paid.sessionId);
        assertThat(rows).hasSize(1);
        SessionExpiryNotice notice = rows.get(0);
        assertThat(notice.getStatus()).isEqualTo(NoticeStatus.PENDING);
        assertThat(notice.getEndAt()).isEqualTo(paid.endAt);
        assertThat(notice.getScheduledAt()).isEqualTo(paid.endAt.minus(Duration.ofMinutes(5)));
        assertThat(notice.getSentAt()).isNull();
    }

    @Test
    void ponovljeniSuccessNePraviDrugiRed() throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, "BG601AA");
        ParkingOrder o = order(pendingOrder(token, vehicle, "Z1", 30, "60.00"));
        String body = Webhooks.event(UUID.randomUUID().toString(), o.getMerchantOrderId(),
                o.getPspTransactionId().toString(), "SUCCESS", "60.00", "RSD");

        webhook(body).andExpect(status().isOk());
        webhook(body).andExpect(status().isOk());
        webhookFor(o.getMerchantOrderId(), "SUCCESS").andExpect(status().isOk());

        ParkingSession session = sessionOf(vehicle);
        assertThat(notices.findBySessionIdOrderByIdAsc(session.getId())).hasSize(1);
    }

    @Test
    void istiSessionIEndAtNeMoguDvaReda() throws Exception {
        Paid paid = paidZ1("BG602AA", 30, "60.00");
        ParkingSession session = sessions.findById(paid.sessionId).orElseThrow();
        SessionExpiryNotice existing = notices.findBySessionIdAndEndAt(paid.sessionId, paid.endAt).orElseThrow();

        assertThatThrownBy(() -> notices.saveAndFlush(SessionExpiryNotice.builder()
                .session(session)
                .user(session.getUser())
                .endAt(paid.endAt)
                .scheduledAt(existing.getScheduledAt())
                .status(NoticeStatus.PENDING)
                .createdAt(clock.instant())
                .build()))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(notices.findBySessionIdOrderByIdAsc(paid.sessionId)).hasSize(1);
    }

    @Test
    void produzenjeOtkazujeStariPendingIZakazujeNoviKraj() throws Exception {
        Paid paid = paidZ2("BG603AA");
        Instant firstEnd = paid.endAt;
        String merchantOrderId = startPending(paid);

        webhookFor(merchantOrderId, "SUCCESS").andExpect(status().isOk());

        ParkingSession session = sessions.findById(paid.sessionId).orElseThrow();
        Instant newEnd = firstEnd.plus(Duration.ofMinutes(30));
        assertThat(session.getEndAt()).isEqualTo(newEnd);

        List<SessionExpiryNotice> rows = notices.findBySessionIdOrderByIdAsc(paid.sessionId);
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).getEndAt()).isEqualTo(firstEnd);
        assertThat(rows.get(0).getStatus()).isEqualTo(NoticeStatus.CANCELLED);
        assertThat(rows.get(1).getEndAt()).isEqualTo(newEnd);
        assertThat(rows.get(1).getStatus()).isEqualTo(NoticeStatus.PENDING);
        assertThat(rows.get(1).getScheduledAt()).isEqualTo(newEnd.minus(Duration.ofMinutes(5)));
    }

    @Test
    void poslatoObavestenjeOstajeSentPosleProduzenja() throws Exception {
        Paid paid = paidZ2("BG604AA");
        SessionExpiryNotice first = notices.findBySessionIdAndEndAt(paid.sessionId, paid.endAt).orElseThrow();
        first.setStatus(NoticeStatus.SENT);
        first.setSentAt(clock.instant());
        notices.saveAndFlush(first);

        webhookFor(startPending(paid), "SUCCESS").andExpect(status().isOk());

        List<SessionExpiryNotice> rows = notices.findBySessionIdOrderByIdAsc(paid.sessionId);
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).getStatus()).isEqualTo(NoticeStatus.SENT);
        assertThat(rows.get(0).getSentAt()).isEqualTo(clock.instant());
        assertThat(rows.get(1).getStatus()).isEqualTo(NoticeStatus.PENDING);
        assertThat(rows.get(1).getEndAt()).isEqualTo(paid.endAt.plus(Duration.ofMinutes(30)));
    }

    @Test
    void istekOtkazujePending() throws Exception {
        Paid paid = paidZ1("BG605AA", 30, "60.00");
        clock.advance(Duration.ofMinutes(31));
        expiry.expireDue();

        assertThat(sessions.findById(paid.sessionId).orElseThrow().getStatus()).isEqualTo(SessionStatus.EXPIRED);
        SessionExpiryNotice notice = notices.findBySessionIdAndEndAt(paid.sessionId, paid.endAt).orElseThrow();
        assertThat(notice.getStatus()).isEqualTo(NoticeStatus.CANCELLED);
    }

    @Test
    void graceOtkazujePendingAKasniSuccessZakazujeNoviKraj() throws Exception {
        Paid paid = paidZ2("BG606AA");
        clock.advance(Duration.ofMinutes(58));
        String merchantOrderId = startPending(paid);
        clock.advance(Duration.ofMinutes(3));
        expiry.expireDue();
        assertThat(sessions.findById(paid.sessionId).orElseThrow().getStatus()).isEqualTo(SessionStatus.GRACE);
        assertThat(notices.findBySessionIdAndEndAt(paid.sessionId, paid.endAt).orElseThrow().getStatus())
                .isEqualTo(NoticeStatus.CANCELLED);

        webhookFor(merchantOrderId, "SUCCESS").andExpect(status().isOk());

        Instant newEnd = paid.endAt.plus(Duration.ofMinutes(30));
        List<SessionExpiryNotice> rows = notices.findBySessionIdOrderByIdAsc(paid.sessionId);
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).getStatus()).isEqualTo(NoticeStatus.CANCELLED);
        assertThat(rows.get(1).getEndAt()).isEqualTo(newEnd);
        assertThat(rows.get(1).getStatus()).isEqualTo(NoticeStatus.PENDING);
        assertThat(rows.get(1).getScheduledAt()).isEqualTo(newEnd.minus(Duration.ofMinutes(5)));
    }

    @Test
    void failedUGraceOstavljaOtkazanoObavestenje() throws Exception {
        Paid paid = paidZ2("BG607AA");
        clock.advance(Duration.ofMinutes(58));
        String merchantOrderId = startPending(paid);
        clock.advance(Duration.ofMinutes(3));
        expiry.expireDue();

        webhookFor(merchantOrderId, "FAILED").andExpect(status().isOk());

        assertThat(sessions.findById(paid.sessionId).orElseThrow().getStatus()).isEqualTo(SessionStatus.EXPIRED);
        assertThat(notices.findBySessionIdOrderByIdAsc(paid.sessionId))
                .extracting(SessionExpiryNotice::getStatus)
                .containsExactly(NoticeStatus.CANCELLED);
    }

    @Test
    void neuspeloPlacanjeNeZakazujeObavestenje() throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, "BG608AA");
        String id = pendingOrder(token, vehicle, "Z1", 30, "60.00");
        long before = notices.count();

        webhookFor(id, "FAILED").andExpect(status().isOk());

        assertThat(sessions.findAll().stream().filter(s -> s.getVehicle().getId().equals(vehicle))).isEmpty();
        assertThat(notices.count()).isEqualTo(before);
    }

    private Paid paidZ1(String registration, int minutes, String amount) throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, registration);
        webhookFor(pendingOrder(token, vehicle, "Z1", minutes, amount), "SUCCESS").andExpect(status().isOk());
        ParkingSession session = sessionOf(vehicle);
        return new Paid(token, session.getId(), session.getEndAt());
    }

    private Paid paidZ2(String registration) throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, registration);
        webhookFor(pendingOrder(token, vehicle, "Z2", 60, "90.00"), "SUCCESS").andExpect(status().isOk());
        ParkingSession session = sessionOf(vehicle);
        return new Paid(token, session.getId(), session.getEndAt());
    }

    private ParkingSession sessionOf(long vehicleId) {
        return sessions.findAll().stream().filter(s -> s.getVehicle().getId().equals(vehicleId))
                .findFirst().orElseThrow();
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

    private record Paid(String token, long sessionId, Instant endAt) {
    }
}
