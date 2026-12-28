package com.example.parking_backend.session;

import com.example.parking_backend.order.OrderStatus;
import com.example.parking_backend.order.OrderType;
import com.example.parking_backend.order.ParkingOrder;
import com.example.parking_backend.support.ApiTestBase;
import com.example.parking_backend.support.WireMockServers;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.time.Duration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Pokretanje produženja i zatvaranje PENDING-a koji ne sme da ostane zaglavljen. */
class ExtensionApiTest extends ApiTestBase {

    @Autowired
    private ParkingSessionRepository sessions;
    @Autowired
    private SessionExtensionRepository extensions;
    @Autowired
    private ExtensionPendingTimeout timeout;

    @Test
    void produzenjeRacunaCenuOdStarogKrajaIPokrecePlacanje() throws Exception {
        Paid paid = paidZ2("BG510AA");
        stubPspInitCreated();

        String body = postExtension(paid.token, paid.sessionId, 30, "45.00")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.amount").value(45.00))
                .andExpect(jsonPath("$.paymentPageUrl").value(containsString("http://localhost:4202/checkout/")))
                .andReturn().getResponse().getContentAsString();
        String merchantOrderId = JsonPath.read(body, "$.merchantOrderId");

        SessionExtension extension = extensions.findByMerchantOrderId(merchantOrderId).orElseThrow();
        ParkingSession session = sessions.findById(paid.sessionId).orElseThrow();
        assertThat(extension.getBaseEndAt()).isEqualTo(session.getEndAt());
        assertThat(extension.getNewEndAt()).isEqualTo(session.getEndAt().plus(Duration.ofMinutes(30)));
        assertThat(order(merchantOrderId).getType()).isEqualTo(OrderType.EXTENSION);
        assertThat(order(merchantOrderId).getAmount()).isEqualByComparingTo("45.00");
        WireMockServers.PSP.verify(1, postRequestedFor(urlPathEqualTo(PSP_TX_PATH)));
    }

    @Test
    void quoteNudiTrajanjaOdKrajaSesije() throws Exception {
        Paid paid = paidZ2("BG511AA");

        mockMvc.perform(get("/api/sessions/" + paid.sessionId + "/extension-quote")
                        .header(HttpHeaders.AUTHORIZATION, bearer(paid.token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.options[0].durationMinutes").value(30))
                .andExpect(jsonPath("$.options[0].amount").value(45.00))
                .andExpect(jsonPath("$.options[1].durationMinutes").value(60))
                .andExpect(jsonPath("$.options[1].amount").value(90.00));
    }

    @Test
    void promenjenaCenaSeOdbijaBezInit() throws Exception {
        Paid paid = paidZ2("BG512AA");
        stubPspInitCreated();

        postExtension(paid.token, paid.sessionId, 30, "1.00")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Cena se promenila"));
        WireMockServers.PSP.verify(0, postRequestedFor(urlPathEqualTo(PSP_TX_PATH)));
        assertThat(extensions.findBySessionIdAndStatus(paid.sessionId, ExtensionStatus.PENDING)).isEmpty();
    }

    @Test
    void tudjaSesijaJe404() throws Exception {
        Paid paid = paidZ2("BG513AA");
        postExtension(newUser(), paid.sessionId, 30, "45.00").andExpect(status().isNotFound());
    }

    @Test
    void isteklaSesijaJe409() throws Exception {
        Paid paid = paidZ2("BG514AA");
        ParkingSession session = sessions.findById(paid.sessionId).orElseThrow();
        session.setStatus(SessionStatus.EXPIRED);
        sessions.save(session);

        postExtension(paid.token, paid.sessionId, 30, "45.00")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Sesija nije aktivna"));
    }

    @Test
    void zonaBezProduzenjaJe422() throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, "BG515AA");
        webhookFor(pendingOrder(token, vehicle, "Z1", 30, "60.00"), "SUCCESS").andExpect(status().isOk());
        long sessionId = sessionOf(vehicle);

        postExtension(token, sessionId, 30, "60.00")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.message").value("Produženje nije dozvoljeno u ovoj zoni"));
    }

    @Test
    void trajanjeVanPravilaJe400() throws Exception {
        Paid paid = paidZ2("BG516AA");
        postExtension(paid.token, paid.sessionId, 15, "22.50").andExpect(status().isBadRequest());
        postExtension(paid.token, paid.sessionId, 150, "225.00").andExpect(status().isBadRequest());
    }

    @Test
    void prekoMaksimumaSesijeJe422() throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, "BG517AA");
        webhookFor(pendingOrder(token, vehicle, "Z2", 90, "135.00"), "SUCCESS").andExpect(status().isOk());
        long sessionId = sessionOf(vehicle);

        postExtension(token, sessionId, 60, "90.00")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.message").value(containsString("Najduže dozvoljeno produženje je 30 min")));
    }

    @Test
    void drugoProduzenjeDokPrvoCekaVracaIstiLink() throws Exception {
        Paid paid = paidZ2("BG518AA");
        stubPspInitCreated();
        String first = postExtension(paid.token, paid.sessionId, 30, "45.00")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String url = JsonPath.read(first, "$.paymentPageUrl");

        postExtension(paid.token, paid.sessionId, 30, "45.00")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Produženje je već u toku"))
                .andExpect(jsonPath("$.paymentPageUrl").value(url));
        WireMockServers.PSP.verify(1, postRequestedFor(urlPathEqualTo(PSP_TX_PATH)));
    }

    @Test
    void trajniNeuspehInitKaPspZatvaraProduzenje() throws Exception {
        Paid paid = paidZ2("BG519AA");
        stubPspInit(aResponse().withStatus(409));

        postExtension(paid.token, paid.sessionId, 30, "45.00").andExpect(status().isBadGateway());

        SessionExtension extension = onlyExtension(paid.sessionId);
        assertThat(extension.getStatus()).isEqualTo(ExtensionStatus.FAILED);
        assertThat(order(extension.getMerchantOrderId()).getStatus()).isEqualTo(OrderStatus.FAILED);
        assertThat(sessions.findById(paid.sessionId).orElseThrow().getEndAt())
                .isEqualTo(paid.endAt);
    }

    @Test
    void privremeniNeuspehInitVraca503IZatvaraProduzenjeDaMozePonovo() throws Exception {
        Paid paid = paidZ2("BG520AA");
        stubPspInit(aResponse().withStatus(503));

        postExtension(paid.token, paid.sessionId, 30, "45.00").andExpect(status().isServiceUnavailable());

        SessionExtension failed = onlyExtension(paid.sessionId);
        assertThat(failed.getStatus()).isEqualTo(ExtensionStatus.FAILED);
        assertThat(order(failed.getMerchantOrderId()).getStatus()).isEqualTo(OrderStatus.FAILED);

        WireMockServers.PSP.resetAll();
        stubPspInitCreated();
        postExtension(paid.token, paid.sessionId, 30, "45.00")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"));
        assertThat(extensions.findBySessionIdAndStatus(paid.sessionId, ExtensionStatus.PENDING)).isPresent();
    }

    @Test
    void pendingStarijiOd20MinBezUspehaPostajeFailedIDokJeSesijaAktivna() throws Exception {
        Paid paid = paidZ2("BG521AA");
        String merchantOrderId = startPending(paid);
        stubPspStatus(order(merchantOrderId), "REDIRECTED");

        clock.advance(Duration.ofMinutes(21));
        timeout.closeStale();

        WireMockServers.PSP.verify(1, getRequestedFor(urlPathEqualTo(PSP_TX_PATH))
                .withQueryParam("merchantOrderId", equalTo(merchantOrderId)));
        assertThat(extensions.findByMerchantOrderId(merchantOrderId).orElseThrow().getStatus())
                .isEqualTo(ExtensionStatus.FAILED);
        assertThat(order(merchantOrderId).getStatus()).isEqualTo(OrderStatus.FAILED);
        ParkingSession session = sessions.findById(paid.sessionId).orElseThrow();
        assertThat(session.getStatus()).isEqualTo(SessionStatus.ACTIVE);
        assertThat(session.getEndAt()).isEqualTo(paid.endAt);
    }

    @Test
    void pendingStarijiOd20MinSaSuccessIdeURefundaciju() throws Exception {
        Paid paid = paidZ2("BG522AA");
        String merchantOrderId = startPending(paid);
        stubPspStatus(order(merchantOrderId), "SUCCESS");

        clock.advance(Duration.ofMinutes(21));
        timeout.closeStale();

        WireMockServers.PSP.verify(1, getRequestedFor(urlPathEqualTo(PSP_TX_PATH))
                .withQueryParam("merchantOrderId", equalTo(merchantOrderId)));
        assertThat(extensions.findByMerchantOrderId(merchantOrderId).orElseThrow().getStatus())
                .isEqualTo(ExtensionStatus.REFUND_PENDING);
        assertThat(order(merchantOrderId).getStatus()).isEqualTo(OrderStatus.REFUND_PENDING);
        ParkingSession session = sessions.findById(paid.sessionId).orElseThrow();
        assertThat(session.getEndAt()).isEqualTo(paid.endAt);
        assertThat(session.getExtensionCount()).isZero();
    }

    @Test
    void successURokuProduzavaSesijuOdBaseEndAt() throws Exception {
        Paid paid = paidZ2("BG523AA");
        String merchantOrderId = startPending(paid);

        webhookFor(merchantOrderId, "SUCCESS").andExpect(status().isOk());

        SessionExtension extension = extensions.findByMerchantOrderId(merchantOrderId).orElseThrow();
        ParkingSession session = sessions.findById(paid.sessionId).orElseThrow();
        assertThat(extension.getStatus()).isEqualTo(ExtensionStatus.APPLIED);
        assertThat(session.getEndAt()).isEqualTo(paid.endAt.plus(Duration.ofMinutes(30)));
        assertThat(session.getExtensionCount()).isEqualTo(1);
        assertThat(session.getAmountPaid()).isEqualByComparingTo("135.00");
        assertThat(order(merchantOrderId).getStatus()).isEqualTo(OrderStatus.PAID);

        postExtension(paid.token, paid.sessionId, 30, "45.00")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.message").value("Dostignut maksimalan broj produženja"));
    }

    private String startPending(Paid paid) throws Exception {
        stubPspInitCreated();
        String body = postExtension(paid.token, paid.sessionId, 30, "45.00")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        WireMockServers.PSP.resetAll();
        return JsonPath.read(body, "$.merchantOrderId");
    }

    private Paid paidZ2(String registration) throws Exception {
        String token = newUser();
        long vehicle = addVehicle(token, registration);
        webhookFor(pendingOrder(token, vehicle, "Z2", 60, "90.00"), "SUCCESS").andExpect(status().isOk());
        ParkingSession session = sessions.findAll().stream()
                .filter(s -> s.getVehicle().getId().equals(vehicle)).findFirst().orElseThrow();
        return new Paid(token, session.getId(), session.getEndAt());
    }

    private long sessionOf(long vehicleId) {
        return sessions.findAll().stream().filter(s -> s.getVehicle().getId().equals(vehicleId))
                .findFirst().orElseThrow().getId();
    }

    private SessionExtension onlyExtension(long sessionId) {
        return extensions.findBySessionIdOrderByCreatedAtAsc(sessionId).get(0);
    }

    private org.springframework.test.web.servlet.ResultActions postExtension(String token, long sessionId,
                                                                            int minutes, String amount)
            throws Exception {
        return mockMvc.perform(post("/api/sessions/" + sessionId + "/extensions")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"durationMinutes":%d,"expectedAmount":%s}""".formatted(minutes, amount)));
    }

    private record Paid(String token, long sessionId, java.time.Instant endAt) {
    }
}
