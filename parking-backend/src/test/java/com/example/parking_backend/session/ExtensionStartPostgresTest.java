package com.example.parking_backend.session;

import com.example.parking_backend.order.CreateOrderRequest;
import com.example.parking_backend.order.OrderService;
import com.example.parking_backend.payment.PaymentOutcome;
import com.example.parking_backend.payment.PaymentOutcomeService;
import com.example.parking_backend.order.EventSource;
import com.example.parking_backend.support.TestClockConfig;
import com.example.parking_backend.support.WireMockServers;
import com.example.parking_backend.user.AppUser;
import com.example.parking_backend.user.AppUserRepository;
import com.example.parking_backend.vehicle.Vehicle;
import com.example.parking_backend.vehicle.VehicleRepository;
import com.example.parking_backend.zone.ParkingZoneRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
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

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Slučaj 6 nad pravim PostgreSQL-om: 10 paralelnih pokretanja produženja iste sesije daju jedno
 * PENDING i jedan init ka PSP-u. Bez Dockera se test preskače.
 */
@SpringBootTest(properties = "spring.jpa.hibernate.ddl-auto=create")
@Import(TestClockConfig.class)
@Testcontainers(disabledWithoutDocker = true)
class ExtensionStartPostgresTest {

    private static final int THREADS = 10;
    private static final String PSP_TX_PATH = "/api/v1/transactions";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired private ExtensionService extensions;
    @Autowired private OrderService orders;
    @Autowired private PaymentOutcomeService outcomes;
    @Autowired private SessionExtensionRepository extensionRows;
    @Autowired private ParkingSessionRepository sessions;
    @Autowired private AppUserRepository users;
    @Autowired private VehicleRepository vehicles;
    @Autowired private ParkingZoneRepository zones;

    @DynamicPropertySource
    static void psp(DynamicPropertyRegistry registry) {
        registry.add("parking.psp.base-url", WireMockServers.PSP::baseUrl);
    }

    @BeforeEach
    void resetPsp() {
        WireMockServers.PSP.resetAll();
        WireMockServers.PSP.stubFor(post(urlPathEqualTo(PSP_TX_PATH)).willReturn(aResponse()
                .withStatus(201).withHeader("Content-Type", "application/json")
                .withBody("""
                        {"pspTransactionId":"{{randomValue type='UUID'}}",
                         "merchantOrderId":"{{jsonPath request.body '$.merchantOrderId'}}",
                         "status":"INITIATED",
                         "amount":{{jsonPath request.body '$.amount'}},
                         "currency":"{{jsonPath request.body '$.currency'}}",
                         "paymentPageUrl":"http://localhost:4202/checkout/{{randomValue type='UUID'}}",
                         "expiresAt":"2026-12-02T10:15:00Z"}""")));
    }

    @Test
    void desetParalelnihZahtevaDajuJednoPendingIJedanInit() throws Exception {
        ParkingSession session = activeZ2Session();
        CreateExtensionRequest request = new CreateExtensionRequest(30, new BigDecimal("45.00"));
        AtomicInteger created = new AtomicInteger();
        AtomicInteger conflict = new AtomicInteger();
        List<Callable<Void>> tasks = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            tasks.add(() -> {
                try {
                    extensions.start(session.getUser().getId(), session.getId(), request);
                    created.incrementAndGet();
                } catch (RuntimeException e) {
                    conflict.incrementAndGet();
                }
                return null;
            });
        }

        race(tasks);

        assertThat(created.get()).isEqualTo(1);
        assertThat(conflict.get()).isEqualTo(THREADS - 1);
        assertThat(extensionRows.findBySessionIdAndStatus(session.getId(), ExtensionStatus.PENDING)).isPresent();
        assertThat(extensionRows.findBySessionIdOrderByCreatedAtAsc(session.getId())).hasSize(1);
        WireMockServers.PSP.verify(1, postRequestedFor(urlPathEqualTo(PSP_TX_PATH)));
    }

    @Test
    void dvaParalelnaSuccessWebhookaPovecavajuEndAtJednom() throws Exception {
        ParkingSession session = activeZ2Session();
        Instant baseEndAt = session.getEndAt();
        ExtensionView started = extensions.start(session.getUser().getId(), session.getId(),
                new CreateExtensionRequest(30, new BigDecimal("45.00")));
        var order = orderRows.findByMerchantOrderId(started.merchantOrderId()).orElseThrow();
        PaymentOutcome success = new PaymentOutcome(order.getMerchantOrderId(), order.getPspTransactionId(),
                "SUCCESS", order.getAmount(), order.getCurrency(), "CARD", UUID.randomUUID().toString(),
                Instant.parse("2026-12-02T10:01:05Z"));
        List<Callable<Void>> tasks = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            tasks.add(() -> {
                outcomes.apply(success, EventSource.PSP_WEBHOOK);
                return null;
            });
        }

        race(tasks);

        ParkingSession updated = sessions.findById(session.getId()).orElseThrow();
        assertThat(updated.getEndAt()).isEqualTo(baseEndAt.plus(Duration.ofMinutes(30)));
        assertThat(updated.getExtensionCount()).isEqualTo(1);
        assertThat(extensionRows.findByMerchantOrderId(started.merchantOrderId()).orElseThrow().getStatus())
                .isEqualTo(ExtensionStatus.APPLIED);
    }

    private ParkingSession activeZ2Session() {
        Instant now = Instant.parse("2026-12-02T10:00:00Z");
        AppUser user = users.save(AppUser.builder().email(UUID.randomUUID() + "@example.com").fullName("Test")
                .passwordHash("x").createdAt(now).build());
        Vehicle vehicle = vehicles.save(Vehicle.builder().owner(user)
                .registration("BG" + (int) (Math.random() * 900 + 100) + "EX").createdAt(now).build());
        long zoneId = zones.findAll().stream().filter(z -> z.getCode().equals("Z2")).findFirst().orElseThrow().getId();
        var created = orders.create(user.getId(), new CreateOrderRequest(zoneId, vehicle.getId(), 60, new BigDecimal("90.00")));
        var order = created.order();
        outcomes.apply(new PaymentOutcome(order.merchantOrderId(),
                ordersRepoPsp(order.merchantOrderId()), "SUCCESS", new BigDecimal("90.00"), "RSD",
                "CARD", UUID.randomUUID().toString(), now), EventSource.PSP_WEBHOOK);
        ParkingSession session = sessions.findAll().stream()
                .filter(s -> s.getVehicle().getId().equals(vehicle.getId()))
                .findFirst().orElseThrow();
        WireMockServers.PSP.resetAll();
        WireMockServers.PSP.stubFor(post(urlPathEqualTo(PSP_TX_PATH)).willReturn(aResponse()
                .withStatus(201).withHeader("Content-Type", "application/json")
                .withBody("""
                        {"pspTransactionId":"{{randomValue type='UUID'}}",
                         "merchantOrderId":"{{jsonPath request.body '$.merchantOrderId'}}",
                         "status":"INITIATED",
                         "amount":{{jsonPath request.body '$.amount'}},
                         "currency":"{{jsonPath request.body '$.currency'}}",
                         "paymentPageUrl":"http://localhost:4202/checkout/{{randomValue type='UUID'}}",
                         "expiresAt":"2026-12-02T10:15:00Z"}""")));
        return session;
    }

    @Autowired
    private com.example.parking_backend.order.ParkingOrderRepository orderRows;

    private UUID ordersRepoPsp(String merchantOrderId) {
        return orderRows.findByMerchantOrderId(merchantOrderId).orElseThrow().getPspTransactionId();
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
