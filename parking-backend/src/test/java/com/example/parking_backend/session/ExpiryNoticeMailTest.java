package com.example.parking_backend.session;

import com.example.parking_backend.support.ApiTestBase;
import com.icegreen.greenmail.util.GreenMail;
import com.icegreen.greenmail.util.ServerSetup;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Slanje obaveštenja preko GreenMail-a: pravi trenutak i sadržaj, nema duplog slanja,
 * SMTP dole pa gore, posle {@code endAt} se ne šalje.
 */
class ExpiryNoticeMailTest extends ApiTestBase {

    private static final int SMTP_PORT = freePort();
    private static final GreenMail SMTP = startSmtp();

    @Autowired
    private ParkingSessionRepository sessions;
    @Autowired
    private SessionExpiryNoticeRepository notices;
    @Autowired
    private ExpiryNoticeDispatcher dispatcher;

    @DynamicPropertySource
    static void mailPort(DynamicPropertyRegistry registry) {
        registry.add("spring.mail.host", () -> "localhost");
        registry.add("spring.mail.port", () -> SMTP.getSmtp().getPort());
        registry.add("spring.mail.properties.mail.smtp.connectiontimeout", () -> "2000");
        registry.add("spring.mail.properties.mail.smtp.timeout", () -> "2000");
        registry.add("spring.mail.properties.mail.smtp.writetimeout", () -> "2000");
    }

    @BeforeEach
    void resetMailbox() {
        SMTP.reset();
    }

    @AfterAll
    static void stopSmtp() {
        SMTP.stop();
    }

    @Test
    void saljeUPravomTrenutkuSaVozilomZonomILinkomBezTokena() throws Exception {
        String email = "mail-" + UUID.randomUUID() + "@example.com";
        Paid paid = paid(email, "BG610AA", "Z1", 30, "60.00");

        clock.advance(Duration.ofMinutes(24));
        assertThat(dispatcher.sendDue()).isZero();
        assertThat(SMTP.getReceivedMessages()).isEmpty();

        clock.advance(Duration.ofMinutes(1));
        assertThat(dispatcher.sendDue()).isEqualTo(1);

        MimeMessage[] inbox = SMTP.getReceivedMessages();
        assertThat(inbox).hasSize(1);
        assertThat(inbox[0].getAllRecipients()[0].toString()).isEqualTo(email);
        String body = inbox[0].getContent().toString();
        assertThat(body).contains("BG 610-AA");
        assertThat(body).contains("Z1");
        assertThat(body).contains("02.12.2026. 11:30");
        assertThat(body).contains("http://localhost:4203/sesije/" + paid.sessionId);
        assertThat(body).doesNotContain("/produzenje");
        assertThat(body).doesNotContain("token");
        assertThat(body).doesNotContain("?");

        SessionExpiryNotice notice = notices.findBySessionIdAndEndAt(paid.sessionId, paid.endAt).orElseThrow();
        assertThat(notice.getStatus()).isEqualTo(NoticeStatus.SENT);
        assertThat(notice.getSentAt()).isEqualTo(clock.instant());
    }

    @Test
    void zonaSaProduzenjemDobijaLinkZaProduzenje() throws Exception {
        String email = "mail-" + UUID.randomUUID() + "@example.com";
        Paid paid = paid(email, "BG611AA", "Z2", 60, "90.00");
        clock.advance(Duration.ofMinutes(55));

        assertThat(dispatcher.sendDue()).isEqualTo(1);

        String body = SMTP.getReceivedMessages()[0].getContent().toString();
        assertThat(body).contains("BG 611-AA");
        assertThat(body).contains("Z2");
        assertThat(body).contains("http://localhost:4203/sesije/" + paid.sessionId + "/produzenje");
        assertThat(body).doesNotContain("token");
    }

    @Test
    void drugiProlazNeSaljePonovo() throws Exception {
        paid("mail-" + UUID.randomUUID() + "@example.com", "BG612AA", "Z1", 30, "60.00");
        clock.advance(Duration.ofMinutes(25));

        assertThat(dispatcher.sendDue()).isEqualTo(1);
        assertThat(dispatcher.sendDue()).isZero();
        assertThat(SMTP.getReceivedMessages()).hasSize(1);
    }

    @Test
    void dveInstanceSaljuSamoJednom() throws Exception {
        Paid paid = paid("mail-" + UUID.randomUUID() + "@example.com", "BG613AA", "Z1", 30, "60.00");
        clock.advance(Duration.ofMinutes(25));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (String instance : new String[]{"instanca-A", "instanca-B"}) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return dispatcher.sendDue(instance);
                }));
            }
            start.countDown();
            int sent = futures.get(0).get() + futures.get(1).get();
            assertThat(sent).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(SMTP.getReceivedMessages()).hasSize(1);
        assertThat(notices.findBySessionIdAndEndAt(paid.sessionId, paid.endAt).orElseThrow().getStatus())
                .isEqualTo(NoticeStatus.SENT);
    }

    @Test
    void smtpDoleOstavljaPendingPaGoreSalje() throws Exception {
        Paid paid = paid("mail-" + UUID.randomUUID() + "@example.com", "BG614AA", "Z1", 30, "60.00");
        clock.advance(Duration.ofMinutes(25));
        int port = SMTP.getSmtp().getPort();
        SMTP.stop();
        try {
            assertThat(dispatcher.sendDue()).isZero();
            SessionExpiryNotice pending = notices.findBySessionIdAndEndAt(paid.sessionId, paid.endAt).orElseThrow();
            assertThat(pending.getStatus()).isEqualTo(NoticeStatus.PENDING);
            assertThat(pending.getSentAt()).isNull();
        } finally {
            SMTP.start();
            assertThat(SMTP.getSmtp().getPort()).isEqualTo(port);
        }

        assertThat(dispatcher.sendDue()).isEqualTo(1);
        assertThat(SMTP.getReceivedMessages()).hasSize(1);
        assertThat(notices.findBySessionIdAndEndAt(paid.sessionId, paid.endAt).orElseThrow().getStatus())
                .isEqualTo(NoticeStatus.SENT);
    }

    @Test
    void posleKrajaSeNeSalje() throws Exception {
        Paid paid = paid("mail-" + UUID.randomUUID() + "@example.com", "BG615AA", "Z1", 30, "60.00");
        clock.advance(Duration.ofMinutes(30));

        assertThat(dispatcher.sendDue()).isZero();
        assertThat(SMTP.getReceivedMessages()).isEmpty();
        assertThat(notices.findBySessionIdAndEndAt(paid.sessionId, paid.endAt).orElseThrow().getStatus())
                .isEqualTo(NoticeStatus.CANCELLED);
    }

    private Paid paid(String email, String registration, String zone, int minutes, String amount) throws Exception {
        String token = register(email);
        long vehicle = addVehicle(token, registration);
        webhookFor(pendingOrder(token, vehicle, zone, minutes, amount), "SUCCESS").andExpect(status().isOk());
        ParkingSession session = sessions.findAll().stream()
                .filter(s -> s.getVehicle().getId().equals(vehicle)).findFirst().orElseThrow();
        return new Paid(token, session.getId(), session.getEndAt());
    }

    private static GreenMail startSmtp() {
        GreenMail smtp = new GreenMail(new ServerSetup(SMTP_PORT, "127.0.0.1", ServerSetup.PROTOCOL_SMTP));
        smtp.start();
        return smtp;
    }

    private static int freePort() {
        try (java.net.ServerSocket socket = new java.net.ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private record Paid(String token, long sessionId, java.time.Instant endAt) {
    }
}
