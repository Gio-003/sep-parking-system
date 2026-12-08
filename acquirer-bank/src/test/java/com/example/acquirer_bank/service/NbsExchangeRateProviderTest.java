package com.example.acquirer_bank.service;

import com.example.acquirer_bank.config.BankProperties;
import com.example.acquirer_bank.config.ExchangeRateProperties;
import com.example.acquirer_bank.config.NbsRateProperties;
import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

/** Srednji kurs NBS sa API-ja (WireMock), keš i rezerva iz konfiguracije. */
class NbsExchangeRateProviderTest {

    private final WireMockServer api = new WireMockServer(options().dynamicPort());
    private NbsExchangeRateProvider provider;

    @BeforeEach
    void start() {
        api.start();
        BankProperties bank = new BankProperties("RSD", "265");
        ConfigExchangeRateProvider fallback = new ConfigExchangeRateProvider(bank,
                new ExchangeRateProperties(Map.of("EUR", new BigDecimal("117.15"))));
        provider = new NbsExchangeRateProvider(bank, fallback,
                new NbsRateProperties(true, api.baseUrl(), Duration.ofHours(1), Duration.ofSeconds(1)),
                Clock.systemUTC());
    }

    @AfterEach
    void stop() {
        api.stop();
    }

    @Test
    void citaSrednjiKursIKesiraGa() {
        api.stubFor(get(urlEqualTo("/currencies/eur/rates/today"))
                .willReturn(okJson("{\"code\":\"EUR\",\"exchange_middle\":117.646,\"parity\":1}")));

        assertThat(provider.rateFor("EUR")).isEqualByComparingTo("117.646");
        assertThat(provider.rateFor("EUR")).isEqualByComparingTo("117.646");
        assertThat(provider.rateFor("RSD")).isEqualByComparingTo("1");
        api.verify(1, getRequestedFor(urlEqualTo("/currencies/eur/rates/today")));
    }

    @Test
    void kadApiNijeDostupanKoristiKursIzKonfiguracije() {
        api.stubFor(get(urlEqualTo("/currencies/eur/rates/today")).willReturn(aResponse().withStatus(503)));

        assertThat(provider.rateFor("EUR")).isEqualByComparingTo("117.15");
    }
}
