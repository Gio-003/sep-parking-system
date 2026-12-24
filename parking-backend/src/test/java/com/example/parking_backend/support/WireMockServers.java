package com.example.parking_backend.support;

import com.github.tomakehurst.wiremock.WireMockServer;

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;

/**
 * Jedan WireMock server za PSP za ceo JVM. Port se ne menja između test klasa, pa Spring može da
 * kešira kontekst koji pokazuje na njega. Testovi pre svakog testa zovu {@code resetAll()}.
 * Šabloni odgovora su uključeni, da init može da vrati merchantOrderId i iznos iz zahteva.
 */
public final class WireMockServers {

    public static final WireMockServer PSP = start();

    private WireMockServers() {
    }

    private static WireMockServer start() {
        WireMockServer server = new WireMockServer(options().dynamicPort().globalTemplating(true));
        server.start();
        Runtime.getRuntime().addShutdownHook(new Thread(server::stop));
        return server;
    }
}
