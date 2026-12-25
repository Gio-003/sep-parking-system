package com.example.parking_backend.session;

import com.example.parking_backend.support.ApiTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Model produženja na H2: GRACE na sesiji i {@code extensionId} u istoriji. Parcijalni unique
 * indeks H2 ne podržava; njega proverava {@link SessionExtensionPostgresTest}.
 */
class SessionExtensionSchemaTest extends ApiTestBase {

    @Autowired
    private ParkingSessionRepository sessions;
    @Autowired
    private SessionExtensionRepository extensions;
    @Autowired
    private SessionStatusHistoryRepository history;

    @Test
    void sesijaMozeBitiUGraceAIstorijaPamtiProduzenje() throws Exception {
        ParkingSession session = paidSession("BG410AA");
        SessionExtension extension = extensions.save(pending(session, "ORD-2026-EXT410AA01"));

        session.setStatus(SessionStatus.GRACE);
        sessions.save(session);
        history.save(SessionStatusHistory.builder()
                .session(session)
                .extension(extension)
                .fromStatus(SessionStatus.ACTIVE)
                .toStatus(SessionStatus.GRACE)
                .endAt(session.getEndAt())
                .reason("Isteklo vreme, produženje čeka plaćanje")
                .occurredAt(clock.instant())
                .build());

        ParkingSession loaded = sessions.findById(session.getId()).orElseThrow();
        assertThat(loaded.getStatus()).isEqualTo(SessionStatus.GRACE);
        assertThat(history.findBySessionIdOrderByIdAsc(session.getId()))
                .anySatisfy(h -> {
                    assertThat(h.getToStatus()).isEqualTo(SessionStatus.GRACE);
                    assertThat(h.getExtension().getId()).isEqualTo(extension.getId());
                });
    }

    @Test
    void posleFailedNoviPendingJeDozvoljen() throws Exception {
        ParkingSession session = paidSession("BG412AA");
        SessionExtension first = extensions.saveAndFlush(pending(session, "ORD-2026-EXT412AA01"));
        first.setStatus(ExtensionStatus.FAILED);
        first.setDecidedAt(clock.instant());
        extensions.saveAndFlush(first);

        SessionExtension second = extensions.saveAndFlush(pending(session, "ORD-2026-EXT412AA02"));
        assertThat(second.getId()).isNotEqualTo(first.getId());
        assertThat(extensions.findBySessionIdAndStatus(session.getId(), ExtensionStatus.PENDING))
                .get().extracting(SessionExtension::getMerchantOrderId).isEqualTo("ORD-2026-EXT412AA02");
    }

    @Test
    void dvaAppliedProduzenjaIsteSesijeSuDozvoljena() throws Exception {
        ParkingSession session = paidSession("BG413AA");
        SessionExtension a = pending(session, "ORD-2026-EXT413AA01");
        a.setStatus(ExtensionStatus.APPLIED);
        SessionExtension b = pending(session, "ORD-2026-EXT413AA02");
        b.setStatus(ExtensionStatus.APPLIED);
        extensions.saveAndFlush(a);
        extensions.saveAndFlush(b);

        assertThat(extensions.findBySessionIdOrderByCreatedAtAsc(session.getId())).hasSize(2);
        assertThat(extensions.existsBySessionIdAndStatus(session.getId(), ExtensionStatus.PENDING)).isFalse();
    }

    private ParkingSession paidSession(String registration) throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, registration);
        webhookFor(pendingOrder(token, vehicle, "Z2", 60, "90.00"), "SUCCESS").andExpect(status().isOk());
        return sessions.findAll().stream().filter(s -> s.getVehicle().getId().equals(vehicle))
                .findFirst().orElseThrow();
    }

    private SessionExtension pending(ParkingSession session, String merchantOrderId) {
        return SessionExtension.builder()
                .session(session)
                .merchantOrderId(merchantOrderId)
                .pspTransactionId(UUID.randomUUID())
                .minutes(30)
                .amount(new BigDecimal("45.00"))
                .currency("RSD")
                .baseEndAt(session.getEndAt())
                .newEndAt(session.getEndAt().plus(Duration.ofMinutes(30)))
                .createdAt(clock.instant())
                .build();
    }
}
