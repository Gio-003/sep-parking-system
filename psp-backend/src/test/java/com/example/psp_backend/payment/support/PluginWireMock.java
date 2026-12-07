package com.example.psp_backend.payment.support;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.springframework.test.context.DynamicPropertyRegistry;

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;

/**
 * Jedan WireMock za ceo test JVM koji glumi card-plugin, da svi testovi koji ga koriste dele
 * isti Spring kontekst (isti URL). Stubovi se brišu pre svakog testa.
 */
public final class PluginWireMock {

    public static final WireMockServer SERVER = new WireMockServer(options().dynamicPort());

    static {
        SERVER.start();
        Runtime.getRuntime().addShutdownHook(new Thread(SERVER::stop));
    }

    private PluginWireMock() {
    }

    public static void register(DynamicPropertyRegistry registry) {
        registry.add("psp.plugins.card.url", () -> SERVER.baseUrl() + "/card");
        registry.add("psp.plugin-client.read-timeout", () -> "2s");
    }
}
