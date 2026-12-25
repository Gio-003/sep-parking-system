package com.example.parking_backend.session;

import com.example.parking_backend.order.OrderStatus;
import com.example.parking_backend.order.OrderType;
import com.example.parking_backend.order.ParkingOrder;
import com.example.parking_backend.order.ParkingOrderRepository;
import com.example.parking_backend.support.TestClockConfig;
import com.example.parking_backend.user.AppUser;
import com.example.parking_backend.user.AppUserRepository;
import com.example.parking_backend.vehicle.Vehicle;
import com.example.parking_backend.vehicle.VehicleRepository;
import com.example.parking_backend.zone.ParkingZone;
import com.example.parking_backend.zone.ParkingZoneRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Parcijalni unique indeks nad pravim PostgreSQL-om: 10 paralelnih inserta PENDING produženja
 * iste sesije daju tačno jedan red. Bez Dockera se test preskače. ddl-auto=create da JVM ne
 * visi na brisanju šeme kad se kontejner već ugasi.
 */
@SpringBootTest(properties = "spring.jpa.hibernate.ddl-auto=create")
@Import(TestClockConfig.class)
@Testcontainers(disabledWithoutDocker = true)
class SessionExtensionPostgresTest {

    private static final int THREADS = 10;

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired private SessionExtensionRepository extensions;
    @Autowired private ParkingSessionRepository sessions;
    @Autowired private ParkingOrderRepository orders;
    @Autowired private AppUserRepository users;
    @Autowired private VehicleRepository vehicles;
    @Autowired private ParkingZoneRepository zones;

    @Test
    void desetParalelnihPendingInsertaDajuJednoProduzenje() throws Exception {
        ParkingSession session = activeSession();
        AtomicInteger accepted = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        List<Callable<Void>> tasks = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            int n = i;
            tasks.add(() -> {
                try {
                    extensions.saveAndFlush(pending(session, "ORD-2026-RACE" + String.format("%08d", n)));
                    accepted.incrementAndGet();
                } catch (DataIntegrityViolationException e) {
                    rejected.incrementAndGet();
                }
                return null;
            });
        }

        race(tasks);

        assertThat(accepted.get()).isEqualTo(1);
        assertThat(rejected.get()).isEqualTo(THREADS - 1);
        assertThat(extensions.findBySessionIdAndStatus(session.getId(), ExtensionStatus.PENDING)).isPresent();
        assertThat(extensions.findBySessionIdOrderByCreatedAtAsc(session.getId())).hasSize(1);
    }

    @Test
    void posleFailedNoviPendingProlaziKrozIndeks() {
        ParkingSession session = activeSession();
        SessionExtension first = extensions.saveAndFlush(pending(session, "ORD-2026-PGFAIL0001"));
        first.setStatus(ExtensionStatus.FAILED);
        first.setDecidedAt(Instant.now());
        extensions.saveAndFlush(first);

        SessionExtension second = extensions.saveAndFlush(pending(session, "ORD-2026-PGFAIL0002"));
        assertThat(extensions.findBySessionIdAndStatus(session.getId(), ExtensionStatus.PENDING))
                .get().extracting(SessionExtension::getId).isEqualTo(second.getId());
    }

    private ParkingSession activeSession() {
        Instant now = Instant.now();
        AppUser user = users.save(AppUser.builder().email(UUID.randomUUID() + "@example.com").fullName("Test")
                .passwordHash("x").createdAt(now).build());
        Vehicle vehicle = vehicles.save(Vehicle.builder().owner(user)
                .registration("BG" + (int) (Math.random() * 900 + 100) + "YY").createdAt(now).build());
        ParkingZone zone = zones.findAll().stream().filter(z -> z.getCode().equals("Z2")).findFirst().orElseThrow();
        ParkingOrder order = orders.save(ParkingOrder.builder()
                .merchantOrderId("ORD-2026-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase())
                .user(user).vehicle(vehicle).zone(zone).type(OrderType.NEW)
                .durationMinutes(60).amount(new BigDecimal("90.00")).currency("RSD")
                .status(OrderStatus.PAID).pspTransactionId(UUID.randomUUID())
                .createdAt(now).updatedAt(now).build());
        ParkingSession session = sessions.save(ParkingSession.builder()
                .user(user).vehicle(vehicle).zone(zone).initialOrder(order)
                .startAt(now).endAt(now.plus(Duration.ofHours(1)))
                .amountPaid(order.getAmount()).currency("RSD")
                .pspTransactionId(order.getPspTransactionId())
                .createdAt(now).build());
        order.setSession(session);
        orders.save(order);
        return session;
    }

    private static SessionExtension pending(ParkingSession session, String merchantOrderId) {
        Instant now = Instant.now();
        return SessionExtension.builder()
                .session(session)
                .merchantOrderId(merchantOrderId)
                .minutes(30)
                .amount(new BigDecimal("45.00"))
                .currency("RSD")
                .baseEndAt(session.getEndAt())
                .newEndAt(session.getEndAt().plus(Duration.ofMinutes(30)))
                .createdAt(now)
                .build();
    }

    private static void race(List<Callable<Void>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Void>> futures = new ArrayList<>();
            for (Callable<Void> task : tasks) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            for (Future<Void> f : futures) {
                f.get();
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
