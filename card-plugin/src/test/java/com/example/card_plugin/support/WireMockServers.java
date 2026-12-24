package com.example.card_plugin.support;

import com.github.tomakehurst.wiremock.WireMockServer;

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;

/**
 * Jedan WireMock server po spoljnom sistemu za ceo JVM (banka; Core u sledećem koraku).
 * Port se ne menja između test klasa, pa Spring može da kešira kontekst koji pokazuje na njega.
 * Testovi pre svakog testa zovu {@code resetAll()}.
 */
public final class WireMockServers {

    public static final WireMockServer BANK = start();
    public static final WireMockServer CORE = start();

    private WireMockServers() {
    }

    private static WireMockServer start() {
        WireMockServer server = new WireMockServer(options().dynamicPort());
        server.start();
        Runtime.getRuntime().addShutdownHook(new Thread(server::stop));
        return server;
    }
}
