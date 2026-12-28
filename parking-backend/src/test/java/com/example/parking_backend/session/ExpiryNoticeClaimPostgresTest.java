package com.example.parking_backend.session;

import com.example.parking_backend.order.OrderStatus;
import com.example.parking_backend.order.OrderType;
import com.example.parking_backend.order.ParkingOrder;
import com.example.parking_backend.order.ParkingOrderRepository;
import com.example.parking_backend.support.MutableClock;
import com.example.parking_backend.support.TestClockConfig;
import com.example.parking_backend.user.AppUser;
import com.example.parking_backend.user.AppUserRepository;
import com.example.parking_backend.vehicle.Vehicle;
import com.example.parking_backend.vehicle.VehicleRepository;
import com.example.parking_backend.zone.ParkingZone;
import com.example.parking_backend.zone.ParkingZoneRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Slanje obaveštenja nad pravim PostgreSQL-om, kao da parking ima dve instance:
 * FOR UPDATE SKIP LOCKED + zakup znače da se nijedan red ne pošalje dvaput i da instanca
 * ne čeka na redove koje drži druga. Bez Dockera se test preskače.
 */
@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=create",
        "spring.jpa.show-sql=true",
        "parking.jobs.enabled=false"
})
@Import({TestClockConfig.class, ExpiryNoticeClaimPostgresTest.RecordingMailConfig.class})
@Testcontainers(disabledWithoutDocker = true)
@ExtendWith(OutputCaptureExtension.class)
class ExpiryNoticeClaimPostgresTest {

    private static final int NOTICES = 40;

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired private MutableClock clock;
    @Autowired private ExpiryNoticeDispatcher dispatcher;
    @Autowired private ExpiryNoticeStore store;
    @Autowired private SessionExpiryNoticeRepository notices;
    @Autowired private ParkingSessionRepository sessions;
    @Autowired private ParkingOrderRepository orders;
    @Autowired private AppUserRepository users;
    @Autowired private VehicleRepository vehicles;
    @Autowired private ParkingZoneRepository zones;
    @Autowired private TransactionTemplate tx;
    @Autowired private RecordingMailer mailer;

    @BeforeEach
    void clean() {
        notices.deleteAll();
        mailer.reset();
        clock.reset();
    }

    @Test
    void dveInstanceSaljuSvakoObavestenjeTacnoJednom(CapturedOutput output) throws Exception {
        List<Long> ids = dueNotices(NOTICES);

        Set<Long> sentIds = ConcurrentHashMap.newKeySet();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 20 && sentIds.size() < NOTICES; round++) {
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Integer>> futures = new ArrayList<>();
                for (String instance : new String[]{"instanca-A", "instanca-B"}) {
                    futures.add(pool.submit(() -> {
                        start.await();
                        return dispatcher.sendDue(instance);
                    }));
                }
                start.countDown();
                for (Future<Integer> f : futures) {
                    f.get(30, TimeUnit.SECONDS);
                }
                notices.findAll().stream()
                        .filter(n -> ids.contains(n.getId()) && n.getStatus() == NoticeStatus.SENT)
                        .map(SessionExpiryNotice::getId)
                        .forEach(sentIds::add);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(sentIds).hasSize(NOTICES);
        assertThat(mailer.sessionIds).hasSize(NOTICES);
        assertThat(new HashSet<>(mailer.sessionIds)).hasSize(NOTICES);
        assertThat(notices.findAll().stream().filter(n -> ids.contains(n.getId())))
                .allSatisfy(n -> assertThat(n.getStatus()).isEqualTo(NoticeStatus.SENT));
        assertThat(output.getAll().toLowerCase())
                .containsPattern("from session_expiry_notice .* for (no key )?update of [a-z0-9_]+ skip locked");
    }

    @Test
    void zakljucanRedSePreskaceBezCekanja() throws Exception {
        List<Long> ids = dueNotices(3);
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        List<Long> heldIds = new ArrayList<>();
        ExecutorService other = Executors.newSingleThreadExecutor();
        try {
            Future<?> holder = other.submit(() -> tx.executeWithoutResult(s -> {
                notices.lockDue(clock.instant(), PageRequest.of(0, 1))
                        .forEach(n -> heldIds.add(n.getId()));
                locked.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

            long start = System.nanoTime();
            List<Long> claimed = store.claim("instanca-A", clock.instant());
            long ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

            assertThat(ms).isLessThan(2_000);
            assertThat(claimed).hasSize(2).doesNotContainAnyElementsOf(heldIds);
            assertThat(claimed).allMatch(ids::contains);
            release.countDown();
            holder.get(10, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            other.shutdownNow();
        }
    }

    private List<Long> dueNotices(int count) {
        Instant now = clock.instant();
        Instant endAt = now.plus(Duration.ofMinutes(30));
        Instant scheduledAt = now.minus(Duration.ofMinutes(1));
        AppUser user = users.save(AppUser.builder()
                .email(UUID.randomUUID() + "@example.com")
                .fullName("Test")
                .passwordHash("x")
                .createdAt(now)
                .build());
        ParkingZone zone = zones.findAll().stream().filter(z -> z.getCode().equals("Z1")).findFirst().orElseThrow();
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Vehicle vehicle = vehicles.save(Vehicle.builder()
                    .owner(user)
                    .registration("BG" + String.format("%03d", 100 + i) + "PG")
                    .createdAt(now)
                    .build());
            ParkingOrder order = orders.save(ParkingOrder.builder()
                    .merchantOrderId("ORD-2026-PGN" + String.format("%08d", i) + UUID.randomUUID().toString()
                            .substring(0, 4).toUpperCase())
                    .user(user).vehicle(vehicle).zone(zone).type(OrderType.NEW)
                    .durationMinutes(30).amount(new BigDecimal("60.00")).currency("RSD")
                    .status(OrderStatus.PAID).pspTransactionId(UUID.randomUUID())
                    .createdAt(now).updatedAt(now).build());
            ParkingSession session = sessions.save(ParkingSession.builder()
                    .user(user).vehicle(vehicle).zone(zone).initialOrder(order)
                    .startAt(now.minus(Duration.ofMinutes(1))).endAt(endAt)
                    .amountPaid(order.getAmount()).currency("RSD")
                    .pspTransactionId(order.getPspTransactionId())
                    .createdAt(now).build());
            order.setSession(session);
            orders.save(order);
            SessionExpiryNotice notice = notices.save(SessionExpiryNotice.builder()
                    .session(session)
                    .user(user)
                    .endAt(endAt)
                    .scheduledAt(scheduledAt)
                    .status(NoticeStatus.PENDING)
                    .createdAt(now)
                    .build());
            ids.add(notice.getId());
        }
        return ids;
    }

    @TestConfiguration
    static class RecordingMailConfig {
        @Bean
        @Primary
        RecordingMailer recordingMailer() {
            return new RecordingMailer();
        }
    }

    static class RecordingMailer implements ExpiryNoticeMailer {
        final List<Long> sessionIds = new ArrayList<>();

        synchronized void reset() {
            sessionIds.clear();
        }

        @Override
        public synchronized void send(String to, String subject, String body) {
            int at = body.indexOf("/sesije/");
            if (at < 0) {
                throw new IllegalStateException("nema linka sesije");
            }
            String rest = body.substring(at + "/sesije/".length());
            int end = 0;
            while (end < rest.length() && Character.isDigit(rest.charAt(end))) {
                end++;
            }
            sessionIds.add(Long.parseLong(rest.substring(0, end)));
        }
    }
}
