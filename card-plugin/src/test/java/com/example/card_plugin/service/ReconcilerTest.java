package com.example.card_plugin.service;

import com.example.card_plugin.model.CardPayment;
import com.example.card_plugin.model.CardPaymentStatus;
import com.example.card_plugin.model.CoreNotifyResult;
import com.example.card_plugin.support.ApiTestBase;
import com.example.card_plugin.support.WireMockServers;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Reconciler se zove ručno. Posebno svojstvo pravi poseban Spring kontekst, a time i posebnu H2
 * bazu (random.uuid u URL-u), pa redovi iz drugih test klasa ne ulaze u prolaze. Redovi iz
 * ranijih testova ove klase mogu da uđu, zato provere gledaju samo putanju/STAN svog plaćanja.
 */
@TestPropertySource(properties = "card.reconciler.batch-size=500")
class ReconcilerTest extends ApiTestBase {

    @Autowired
    private Reconciler reconciler;

    @BeforeEach
    void startLater() {
        clock.set(Instant.parse("2030-01-01T00:00:00Z"));
    }

    @Test
    void pendingPosleRokaFormeIGracePeriodaPitaBanku() throws Exception {
        CardPayment p = initPending("250.00"); // forma važi 15 min
        stubBankStatus(p, "EXPIRED");
        stubCoreAccepts();

        clock.advance(Duration.ofMinutes(16)); // rok prošao, grace (2m) nije
        reconciler.reconcileOnce();
        assertThat(bankCallsFor(p)).isZero();

        clock.advance(Duration.ofMinutes(2));
        reconciler.reconcileOnce();
        CardPayment stored = repository.findById(p.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(CardPaymentStatus.EXPIRED);
        assertThat(stored.getCoreNotifyResult()).isEqualTo(CoreNotifyResult.ACCEPTED);
    }

    @Test
    void initKojiNikadNijeStigaoDoBankeIdeUError() throws Exception {
        CardPayment p = initiatedAfterBankTimeout();
        WireMockServers.BANK.stubFor(get(urlPathEqualTo(BANK_STATUS_PATH)).willReturn(bankError(404, "Ne postoji")));
        stubCoreAccepts();

        clock.advance(Duration.ofMinutes(16));
        reconciler.reconcileOnce();
        assertThat(bankCallsFor(p)).as("pre initiated-timeout (17m) se banka ne pita").isZero();

        clock.advance(Duration.ofMinutes(2));
        reconciler.reconcileOnce();
        CardPayment stored = repository.findById(p.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(CardPaymentStatus.ERROR);
        String coreBody = WireMockServers.CORE.findAll(postRequestedFor(
                urlPathEqualTo(coreStatusPath(p.getPspTransactionId())))).get(0).getBodyAsString();
        assertThat((String) JsonPath.read(coreBody, "$.status")).isEqualTo("ERROR");
        assertThat((Object) JsonPath.read(coreBody, "$.paymentId")).isNull();
    }

    @Test
    void initCijiOdgovorJeIzgubljenDobijaIshodIPaymentIdOdBanke() throws Exception {
        CardPayment p = initiatedAfterBankTimeout();
        CardPayment asBankSeesIt = CardPayment.builder().paymentId(UUID.randomUUID())
                .acquirerMerchantId(p.getAcquirerMerchantId()).stan(p.getStan()).pspTimestamp(p.getPspTimestamp())
                .amount(p.getAmount()).currency(p.getCurrency()).build();
        stubBankStatus(asBankSeesIt, "RESERVED");
        stubCoreAccepts();

        clock.advance(Duration.ofMinutes(18));
        reconciler.reconcileOnce();

        CardPayment stored = repository.findById(p.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(CardPaymentStatus.SUCCESS);
        assertThat(stored.getPaymentId()).isEqualTo(asBankSeesIt.getPaymentId());
        assertThat(stored.getGlobalTransactionId()).isEqualTo(GTID);
    }

    @Test
    void neisporucenStatusSeSaljePonovoPosleNotifyGrace() throws Exception {
        CardPayment p = initPending("250.00");
        repository.applyFinalStatus(p.getId(), CardPaymentStatus.SUCCESS, p.getPaymentId(), GTID,
                clock.instant(), clock.instant());
        stubCoreAccepts();

        clock.advance(Duration.ofSeconds(30)); // pozadinsko javljanje možda još traje
        reconciler.reconcileOnce();
        WireMockServers.CORE.verify(0, postRequestedFor(urlPathEqualTo(coreStatusPath(p.getPspTransactionId()))));

        clock.advance(Duration.ofSeconds(31));
        reconciler.reconcileOnce();
        WireMockServers.CORE.verify(1, postRequestedFor(urlPathEqualTo(coreStatusPath(p.getPspTransactionId()))));
        assertThat(repository.findById(p.getId()).orElseThrow().getCoreNotifyResult())
                .isEqualTo(CoreNotifyResult.ACCEPTED);

        clock.advance(Duration.ofMinutes(5));
        reconciler.reconcileOnce();
        WireMockServers.CORE.verify(1, postRequestedFor(urlPathEqualTo(coreStatusPath(p.getPspTransactionId()))));
    }

    @Test
    void bankaNedostupnaNeZaustavljaProlaz() throws Exception {
        CardPayment first = initPending("10.00");
        CardPayment second = initPending("20.00");
        WireMockServers.BANK.stubFor(get(urlPathEqualTo(BANK_STATUS_PATH)).willReturn(aResponse().withStatus(500)));
        stubBankStatus(second, "DECLINED"); // poklapa se samo za drugi STAN
        stubCoreAccepts();

        clock.advance(Duration.ofMinutes(20));
        reconciler.reconcileOnce();

        assertThat(repository.findStatus(first.getPspTransactionId())).contains(CardPaymentStatus.PENDING);
        assertThat(repository.findStatus(second.getPspTransactionId())).contains(CardPaymentStatus.FAILED);
        WireMockServers.CORE.verify(0, postRequestedFor(urlPathMatching(".*" + first.getPspTransactionId() + ".*")));
    }

    /** Init na koji banka nije odgovorila na vreme: red ostaje INITIATED bez PAYMENT_ID-a. */
    private CardPayment initiatedAfterBankTimeout() throws Exception {
        UUID pspTransactionId = UUID.randomUUID();
        stubBankCreate(aResponse().withStatus(201).withFixedDelay(1500));
        postInit(initJson(pspTransactionId, "75.50")).andExpect(status().isBadGateway());
        WireMockServers.BANK.resetAll();
        CardPayment p = repository.findByPspTransactionId(pspTransactionId).orElseThrow();
        assertThat(p.getStatus()).isEqualTo(CardPaymentStatus.INITIATED);
        return p;
    }

    private static int bankCallsFor(CardPayment p) {
        return WireMockServers.BANK.findAll(getRequestedFor(urlPathEqualTo(BANK_STATUS_PATH))).stream()
                .filter(r -> p.getStan().equals(r.queryParameter("stan").firstValue()))
                .toList().size();
    }
}
