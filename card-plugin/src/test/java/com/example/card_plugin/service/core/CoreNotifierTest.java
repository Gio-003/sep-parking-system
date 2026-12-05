package com.example.card_plugin.service.core;

import com.example.card_plugin.model.CardPayment;
import com.example.card_plugin.model.CardPaymentStatus;
import com.example.card_plugin.model.CoreNotifyResult;
import com.example.card_plugin.support.ApiTestBase;
import com.example.card_plugin.support.WireMockServers;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

/** Ponavljanje i zaustavljanje javljanja Core-u. */
class CoreNotifierTest extends ApiTestBase {

    @Autowired
    private CoreNotifier notifier;

    @Test
    void ponavljaNa5xxDokCoreNePrimi() throws Exception {
        CardPayment p = finalPayment();
        String path = coreStatusPath(p.getPspTransactionId());
        WireMockServers.CORE.stubFor(post(urlPathEqualTo(path)).inScenario("retry")
                .whenScenarioStateIs(Scenario.STARTED).willReturn(aResponse().withStatus(500))
                .willSetStateTo("drugi"));
        WireMockServers.CORE.stubFor(post(urlPathEqualTo(path)).inScenario("retry")
                .whenScenarioStateIs("drugi").willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER))
                .willSetStateTo("treci"));
        WireMockServers.CORE.stubFor(post(urlPathEqualTo(path)).inScenario("retry")
                .whenScenarioStateIs("treci").willReturn(aResponse().withStatus(204)));

        assertThat(notifier.deliver(p.getId(), 3)).isTrue();

        WireMockServers.CORE.verify(3, postRequestedFor(urlPathEqualTo(path)));
        CardPayment stored = repository.findById(p.getId()).orElseThrow();
        assertThat(stored.getCoreNotifyResult()).isEqualTo(CoreNotifyResult.ACCEPTED);
        assertThat(stored.getCoreNotifyAttempts()).isEqualTo(3);
    }

    @Test
    void na409IliNa404StajeOdmah() throws Exception {
        CardPayment conflict = finalPayment();
        stubCore(aResponse().withStatus(409));
        assertThat(notifier.deliver(conflict.getId(), 3)).isTrue();
        WireMockServers.CORE.verify(1, postRequestedFor(urlPathEqualTo(coreStatusPath(conflict.getPspTransactionId()))));
        assertThat(repository.findById(conflict.getId()).orElseThrow().getCoreNotifyResult())
                .isEqualTo(CoreNotifyResult.CONFLICT);

        CardPayment unknown = finalPayment();
        stubCore(aResponse().withStatus(404));
        assertThat(notifier.deliver(unknown.getId(), 3)).isTrue();
        WireMockServers.CORE.verify(1, postRequestedFor(urlPathEqualTo(coreStatusPath(unknown.getPspTransactionId()))));
        assertThat(repository.findById(unknown.getId()).orElseThrow().getCoreNotifyResult())
                .isEqualTo(CoreNotifyResult.NOT_FOUND);
    }

    @Test
    void posleSvihNeuspelihPokusajaOstavljaReconcileru() throws Exception {
        CardPayment p = finalPayment();
        stubCore(aResponse().withStatus(503));

        assertThat(notifier.deliver(p.getId(), 3)).isFalse();

        WireMockServers.CORE.verify(3, postRequestedFor(urlPathEqualTo(coreStatusPath(p.getPspTransactionId()))));
        CardPayment stored = repository.findById(p.getId()).orElseThrow();
        assertThat(stored.getCoreNotifiedAt()).isNull();
        assertThat(stored.getCoreNotifyAttempts()).isEqualTo(3);
    }

    @Test
    void pogresanTokenSePonavljaKaoPrivremenaGreska() throws Exception {
        CardPayment p = finalPayment();
        stubCore(aResponse().withStatus(401));

        assertThat(notifier.deliver(p.getId(), 2)).isFalse();
        WireMockServers.CORE.verify(2, postRequestedFor(urlPathEqualTo(coreStatusPath(p.getPspTransactionId()))));
    }

    @Test
    void vecIsporucenStatusSeNeSaljePonovo() throws Exception {
        CardPayment p = finalPayment();
        stubCoreAccepts();
        assertThat(notifier.deliver(p.getId(), 3)).isTrue();
        assertThat(notifier.deliver(p.getId(), 3)).isTrue();

        WireMockServers.CORE.verify(1, postRequestedFor(urlPathEqualTo(coreStatusPath(p.getPspTransactionId()))));
    }

    @Test
    void neSaljeStatusKojiNijeZavrsni() throws Exception {
        CardPayment p = initPending("10.00");
        stubCoreAccepts();

        assertThat(notifier.deliver(p.getId(), 3)).isFalse();
        WireMockServers.CORE.verify(0, postRequestedFor(urlPathEqualTo(coreStatusPath(p.getPspTransactionId()))));
    }

    /** PENDING plaćanje kome je upisan završni status, bez javljanja Core-u. */
    private CardPayment finalPayment() throws Exception {
        CardPayment p = initPending("10.00");
        repository.applyFinalStatus(p.getId(), CardPaymentStatus.SUCCESS, p.getPaymentId(), GTID,
                Instant.parse("2026-12-02T10:05:00Z"), clock.instant());
        return repository.findById(p.getId()).orElseThrow();
    }
}
