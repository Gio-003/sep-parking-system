package com.example.parking_backend.payment;

import com.example.parking_backend.common.ParkingException;
import com.example.parking_backend.order.CreateOrderRequest;
import com.example.parking_backend.order.OrderService;
import com.example.parking_backend.order.OrderStatus;
import com.example.parking_backend.order.OrderType;
import com.example.parking_backend.order.ParkingOrder;
import com.example.parking_backend.order.ParkingOrderRepository;
import com.example.parking_backend.session.ParkingSessionRepository;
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
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Istovremeni ishodi nad pravim PostgreSQL-om (zaključavanje redova, jedinstveni ključevi):
 * dupli klik, isti webhook više puta u isto vreme i istovremene uplate za isto vozilo. Bez Dockera
 * se test preskače. ddl-auto=create (ne create-drop) da JVM ne visi na brisanju šeme kad se
 * kontejner već ugasi.
 */
@SpringBootTest(properties = "spring.jpa.hibernate.ddl-auto=create")
@Import(TestClockConfig.class)
@Testcontainers(disabledWithoutDocker = true)
class ConcurrentPaymentPostgresTest {

    private static final int THREADS = 8;

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired private PspWebhookService webhooks;
    @Autowired private OrderService orderService;
    @Autowired private ParkingOrderRepository orders;
    @Autowired private ParkingSessionRepository sessions;
    @Autowired private ReceivedWebhookRepository received;
    @Autowired private AppUserRepository users;
    @Autowired private VehicleRepository vehicles;
    @Autowired private ParkingZoneRepository zones;

    private Vehicle vehicle() {
        Instant now = Instant.now();
        AppUser user = users.save(AppUser.builder().email(UUID.randomUUID() + "@example.com").fullName("Test")
                .passwordHash("x").createdAt(now).build());
        return vehicles.save(Vehicle.builder().owner(user).registration("BG" + (int) (Math.random() * 900 + 100) + "ZZ")
                .createdAt(now).build());
    }

    private ParkingOrder pending(Vehicle vehicle, int minutes) {
        ParkingZone zone = zones.findAll().stream().filter(z -> z.getCode().equals("G1")).findFirst().orElseThrow();
        Instant now = Instant.now();
        return orders.save(ParkingOrder.builder()
                .merchantOrderId("ORD-2026-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase())
                .user(vehicle.getOwner()).vehicle(vehicle).zone(zone).type(OrderType.NEW)
                .durationMinutes(minutes).amount(new BigDecimal("100.00")).currency("RSD")
                .status(OrderStatus.PENDING).pspTransactionId(UUID.randomUUID())
                .createdAt(now).updatedAt(now).build());
    }

    private static PspWebhookEvent success(ParkingOrder o, String eventId) {
        return new PspWebhookEvent(eventId, "transaction.status", o.getPspTransactionId(), o.getMerchantOrderId(),
                "SUCCESS", new BigDecimal("100.00"), "RSD", "CARD", UUID.randomUUID().toString(), Instant.now(),
                Instant.now());
    }

    /** Pokreće sve zadatke istovremeno (zajednički start) i čeka da se završe. */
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

    private long sessionsOf(Vehicle v) {
        return sessions.findAll().stream().filter(s -> s.getVehicle().getId().equals(v.getId())).count();
    }

    @Test
    void istiWebhookIstovremenoPraviJednuSesiju() throws Exception {
        Vehicle v = vehicle();
        ParkingOrder o = pending(v, 60);
        PspWebhookEvent event = success(o, UUID.randomUUID().toString());
        List<Callable<Void>> tasks = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            tasks.add(() -> {
                try {
                    webhooks.handle(event);
                } catch (DataIntegrityViolationException duplicate) {
                    // isto kao u PspWebhookController-u: drugi prijem istog događaja se poništava
                }
                return null;
            });
        }

        race(tasks);

        assertThat(orders.findByMerchantOrderId(o.getMerchantOrderId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.PAID);
        assertThat(sessionsOf(v)).isEqualTo(1);
        assertThat(received.findAll()).filteredOn(r -> r.getEventId().equals(event.eventId())).hasSize(1);
    }

    @Test
    void dveUplateZaIstoVoziloDajuJednuSesijuIJednuRefundaciju() throws Exception {
        Vehicle v = vehicle();
        List<ParkingOrder> paid = List.of(pending(v, 60), pending(v, 120), pending(v, 180), pending(v, 240));
        List<Callable<Void>> tasks = new ArrayList<>();
        for (ParkingOrder o : paid) {
            tasks.add(() -> {
                webhooks.handle(success(o, UUID.randomUUID().toString()));
                return null;
            });
        }

        race(tasks);

        List<OrderStatus> statuses = paid.stream()
                .map(o -> orders.findByMerchantOrderId(o.getMerchantOrderId()).orElseThrow().getStatus()).toList();
        assertThat(statuses).containsOnlyOnce(OrderStatus.PAID);
        assertThat(statuses).filteredOn(s -> s == OrderStatus.REFUND_PENDING).hasSize(3);
        assertThat(sessionsOf(v)).isEqualTo(1);
    }

    @Test
    void istovremeniDupliKlikPraviJednuPorudzbinu() throws Exception {
        Vehicle v = vehicle();
        long zoneId = zones.findAll().stream().filter(z -> z.getCode().equals("G1")).findFirst().orElseThrow().getId();
        // 11:00 po lokalnom vremenu (MutableClock), garaža: 1 h = 100 RSD
        CreateOrderRequest request = new CreateOrderRequest(zoneId, v.getId(), 60, new BigDecimal("100.00"));
        List<Callable<Void>> tasks = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            tasks.add(() -> {
                try {
                    orderService.create(v.getOwner().getId(), request);
                } catch (ParkingException pspUnavailable) {
                    // PSP u ovom testu nije dostupan (503): porudžbina ostaje CREATED
                }
                return null;
            });
        }

        race(tasks);

        assertThat(orders.findAll()).filteredOn(o -> o.getVehicle().getId().equals(v.getId())).hasSize(1);
    }
}
