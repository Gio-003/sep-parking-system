package com.example.parking_backend.session;

import com.example.parking_backend.support.ApiTestBase;
import com.example.parking_backend.support.WireMockServers;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Produženje dok SMTP još traje: stari red ostaje CANCELLED, SENT se ne upisuje preko njega,
 * novi kraj dobija novi PENDING.
 */
@Import({com.example.parking_backend.support.TestClockConfig.class, ExpiryNoticeSendRaceTest.BlockingMailConfig.class})
class ExpiryNoticeSendRaceTest extends ApiTestBase {

    @Autowired
    private ParkingSessionRepository sessions;
    @Autowired
    private SessionExpiryNoticeRepository notices;
    @Autowired
    private ExpiryNoticeDispatcher dispatcher;
    @Autowired
    private BlockingMailer mailer;

    @BeforeEach
    void resetMailer() {
        mailer.reset();
    }

    @Test
    void produzenjeTokomSlanjaNeOznacavaStariRedKaoSent() throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, "BG616AA");
        webhookFor(pendingOrder(token, vehicle, "Z2", 60, "90.00"), "SUCCESS").andExpect(status().isOk());
        ParkingSession session = sessions.findAll().stream()
                .filter(s -> s.getVehicle().getId().equals(vehicle)).findFirst().orElseThrow();
        Instant firstEnd = session.getEndAt();
        clock.advance(Duration.ofMinutes(55));

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<Integer> sending = pool.submit(() -> dispatcher.sendDue("instanca-A"));
            assertThat(mailer.entered.await(10, TimeUnit.SECONDS)).isTrue();

            stubPspInitCreated();
            String merchantOrderId = JsonPath.read(mockMvc.perform(post("/api/sessions/" + session.getId() + "/extensions")
                            .header(HttpHeaders.AUTHORIZATION, bearer(token))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"durationMinutes\":30,\"expectedAmount\":45.00}"))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString(), "$.merchantOrderId");
            WireMockServers.PSP.resetAll();
            webhookFor(merchantOrderId, "SUCCESS").andExpect(status().isOk());

            mailer.release.countDown();
            sending.get(10, TimeUnit.SECONDS);
        } finally {
            mailer.release.countDown();
            pool.shutdownNow();
        }

        List<SessionExpiryNotice> rows = notices.findBySessionIdOrderByIdAsc(session.getId());
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).getEndAt()).isEqualTo(firstEnd);
        assertThat(rows.get(0).getStatus()).isEqualTo(NoticeStatus.CANCELLED);
        assertThat(rows.get(0).getSentAt()).isNull();
        assertThat(rows.get(1).getEndAt()).isEqualTo(firstEnd.plus(Duration.ofMinutes(30)));
        assertThat(rows.get(1).getStatus()).isEqualTo(NoticeStatus.PENDING);
        assertThat(mailer.bodies).hasSize(1);
    }

    @TestConfiguration
    static class BlockingMailConfig {
        @Bean
        @Primary
        BlockingMailer blockingMailer() {
            return new BlockingMailer();
        }
    }

    static class BlockingMailer implements ExpiryNoticeMailer {
        volatile CountDownLatch entered = new CountDownLatch(1);
        volatile CountDownLatch release = new CountDownLatch(1);
        final List<String> bodies = new CopyOnWriteArrayList<>();

        void reset() {
            entered = new CountDownLatch(1);
            release = new CountDownLatch(1);
            bodies.clear();
        }

        @Override
        public void send(String to, String subject, String body) {
            bodies.add(body);
            entered.countDown();
            try {
                if (!release.await(15, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("test nije pustio SMTP");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }
}
