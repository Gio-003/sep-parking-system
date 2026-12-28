package com.example.parking_backend.auth;

import com.example.parking_backend.session.NoticeStatus;
import com.example.parking_backend.session.ParkingSession;
import com.example.parking_backend.session.ParkingSessionRepository;
import com.example.parking_backend.session.SessionExpiryNotice;
import com.example.parking_backend.session.SessionExpiryNoticeRepository;
import com.example.parking_backend.support.ApiTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ProfileApiTest extends ApiTestBase {

    @Autowired
    private ParkingSessionRepository sessions;
    @Autowired
    private SessionExpiryNoticeRepository notices;

    @Test
    void profilVracaPodrazumevanihPetMinuta() throws Exception {
        String token = newUser();
        mockMvc.perform(get("/api/profile").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notifyBeforeMinutes").value(5));
    }

    @Test
    void izmenaPreracunavaPendingINeDiraSent() throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, "BG620AA");
        webhookFor(pendingOrder(token, vehicle, "Z2", 60, "90.00"), "SUCCESS").andExpect(status().isOk());
        ParkingSession session = sessions.findAll().stream()
                .filter(s -> s.getVehicle().getId().equals(vehicle)).findFirst().orElseThrow();

        SessionExpiryNotice pending = notices.findBySessionIdAndEndAt(session.getId(), session.getEndAt()).orElseThrow();
        assertThat(pending.getScheduledAt()).isEqualTo(session.getEndAt().minus(Duration.ofMinutes(5)));

        mockMvc.perform(put("/api/profile").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notifyBeforeMinutes\":15}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notifyBeforeMinutes").value(15));

        SessionExpiryNotice after = notices.findById(pending.getId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(NoticeStatus.PENDING);
        assertThat(after.getScheduledAt()).isEqualTo(session.getEndAt().minus(Duration.ofMinutes(15)));

        after.setStatus(NoticeStatus.SENT);
        after.setSentAt(clock.instant());
        notices.saveAndFlush(after);

        mockMvc.perform(put("/api/profile").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notifyBeforeMinutes\":20}"))
                .andExpect(status().isOk());

        SessionExpiryNotice sent = notices.findById(pending.getId()).orElseThrow();
        assertThat(sent.getStatus()).isEqualTo(NoticeStatus.SENT);
        assertThat(sent.getScheduledAt()).isEqualTo(session.getEndAt().minus(Duration.ofMinutes(15)));
        mockMvc.perform(get("/api/profile").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(jsonPath("$.notifyBeforeMinutes").value(20));
    }

    @Test
    void vanOpsegaSeOdbija() throws Exception {
        String token = newUser();
        mockMvc.perform(put("/api/profile").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notifyBeforeMinutes\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("notifyBeforeMinutes"));
        mockMvc.perform(put("/api/profile").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notifyBeforeMinutes\":61}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/profile").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(jsonPath("$.notifyBeforeMinutes").value(5));
    }

    @Test
    void bezPrijaveNemaProfila() throws Exception {
        mockMvc.perform(get("/api/profile")).andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/profile").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notifyBeforeMinutes\":10}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tudjiPendingSeNePomera() throws Exception {
        String first = newUser();
        String second = newUser();
        long vehicle = addVehicle(first, "BG621AA");
        webhookFor(pendingOrder(first, vehicle, "Z1", 30, "60.00"), "SUCCESS").andExpect(status().isOk());
        ParkingSession session = sessions.findAll().stream()
                .filter(s -> s.getVehicle().getId().equals(vehicle)).findFirst().orElseThrow();

        mockMvc.perform(put("/api/profile").header(HttpHeaders.AUTHORIZATION, bearer(second))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notifyBeforeMinutes\":25}"))
                .andExpect(status().isOk());

        List<SessionExpiryNotice> rows = notices.findBySessionIdOrderByIdAsc(session.getId());
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getScheduledAt()).isEqualTo(session.getEndAt().minus(Duration.ofMinutes(5)));
    }
}
