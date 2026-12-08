package com.example.parking_backend.payment;

import com.example.parking_backend.order.OrderStatus;
import com.example.parking_backend.order.ParkingOrder;
import com.example.parking_backend.session.ParkingSession;
import com.example.parking_backend.session.ParkingSessionRepository;
import com.example.parking_backend.support.ApiTestBase;
import com.example.parking_backend.support.Webhooks;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WebhookApiTest extends ApiTestBase {

    @Autowired
    private ParkingSessionRepository sessions;

    private List<ParkingSession> sessionsOf(long vehicleId) {
        return sessions.findAll().stream().filter(s -> s.getVehicle().getId().equals(vehicleId)).toList();
    }

    private String event(ParkingOrder o, String status, String amount, String currency) {
        return Webhooks.event(UUID.randomUUID().toString(), o.getMerchantOrderId(), o.getPspTransactionId().toString(),
                status, amount, currency);
    }

    @Test
    void uspesnoPlacanjeAktiviraSesijuOdTrenutkaPotvrde() throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, "BG200AA");
        String id = pendingOrder(token, vehicle, "Z1", 60, "120.00");
        clock.advance(Duration.ofMinutes(2)); // kupac je plaćao 2 min

        webhookFor(id, "SUCCESS").andExpect(status().isOk());

        ParkingOrder order = order(id);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(order.getGlobalTransactionId()).isNotNull();
        ParkingSession s = sessionsOf(vehicle).get(0);
        assertThat(s.getStartAt()).isEqualTo(clock.instant());
        assertThat(s.getEndAt()).isEqualTo(clock.instant().plus(Duration.ofMinutes(60)));
        assertThat(s.getAmountPaid()).isEqualByComparingTo("120.00");
        assertThat(s.getPspTransactionId()).isEqualTo(order.getPspTransactionId());
    }

    @Test
    void istiDogadjajViseputaPraviJednuSesiju() throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, "BG201AA");
        ParkingOrder o = order(pendingOrder(token, vehicle, "Z1", 30, "60.00"));
        String body = event(o, "SUCCESS", "60.00", "RSD");

        webhook(body).andExpect(status().isOk());
        webhook(body).andExpect(status().isOk());
        webhook(event(o, "SUCCESS", "60.00", "RSD")).andExpect(status().isOk()); // isti ishod, drugi eventId

        assertThat(sessionsOf(vehicle)).hasSize(1);
    }

    @Test
    void neispravanIliStarPotpisSeOdbija() throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, "BG202AA");
        ParkingOrder o = order(pendingOrder(token, vehicle, "Z1", 30, "60.00"));
        String body = event(o, "SUCCESS", "60.00", "RSD");
        long now = clock.instant().getEpochSecond();

        webhook(body, null).andExpect(status().isUnauthorized());
        webhook(body, Webhooks.signature("pogresna-tajna", now, body)).andExpect(status().isUnauthorized());
        webhook(body.replace("60.00", "1.00"), Webhooks.signature(Webhooks.SECRET, now, body))
                .andExpect(status().isUnauthorized()); // telo izmenjeno posle potpisa
        webhook(body, Webhooks.signature(Webhooks.SECRET, now - 360, body))
                .andExpect(status().isUnauthorized()); // stariji od 5 min

        assertThat(order(o.getMerchantOrderId()).getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(sessionsOf(vehicle)).isEmpty();
    }

    @Test
    void neuspesnoIIstekloPlacanjeNeAktivirajuSesiju() throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, "BG204AA");
        String failed = pendingOrder(token, vehicle, "Z1", 30, "60.00");
        String expired = pendingOrder(token, vehicle, "Z1", 60, "120.00");

        webhookFor(failed, "FAILED").andExpect(status().isOk());
        webhookFor(expired, "EXPIRED").andExpect(status().isOk());

        assertThat(order(failed).getStatus()).isEqualTo(OrderStatus.FAILED);
        assertThat(order(expired).getStatus()).isEqualTo(OrderStatus.EXPIRED);
        assertThat(sessionsOf(vehicle)).isEmpty();
    }

    @Test
    void drugiIznosIliValutaSeNePrimenjuju() throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, "BG206AA");
        ParkingOrder o = order(pendingOrder(token, vehicle, "Z1", 30, "60.00"));

        webhook(event(o, "SUCCESS", "1.00", "RSD")).andExpect(status().isOk());
        webhook(event(o, "SUCCESS", "60.00", "EUR")).andExpect(status().isOk());

        assertThat(order(o.getMerchantOrderId()).getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(sessionsOf(vehicle)).isEmpty();
    }

    @Test
    void zavrsniStatusSeNePrepisuje() throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, "BG207AA");
        String id = pendingOrder(token, vehicle, "Z1", 30, "60.00");
        webhookFor(id, "SUCCESS").andExpect(status().isOk());

        webhookFor(id, "FAILED").andExpect(status().isOk());

        assertThat(order(id).getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(sessionsOf(vehicle)).hasSize(1);
    }

    @Test
    void voziloSaAktivnomSesijom() throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, "BG208AA");
        // dve porudžbine napravljene pre nego što je ijedna plaćena (npr. dva taba)
        String first = pendingOrder(token, vehicle, "Z1", 30, "60.00");
        String second = pendingOrder(token, vehicle, "Z2", 60, "90.00");

        webhookFor(first, "SUCCESS").andExpect(status().isOk());
        webhookFor(second, "SUCCESS").andExpect(status().isOk());

        assertThat(order(second).getStatus()).isEqualTo(OrderStatus.REFUND_PENDING);
        assertThat(sessionsOf(vehicle)).hasSize(1);
        // nova kupovina dok sesija traje se odbija odmah
        postOrder(token, zoneId("Z2"), vehicle, 30, "45.00")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("već ima aktivnu sesiju")));
    }
}
