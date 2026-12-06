package com.example.psp_backend.payment.webhook;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.net.ssl.SSLSocketFactory;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

class PinnedHttpSenderTest {

    private static final WireMockServer PARKING = new WireMockServer(options().dynamicPort());
    private static final ScheduledExecutorService WATCHDOG = Executors.newSingleThreadScheduledExecutor();
    private static final byte[] BODY = "{\"status\":\"SUCCESS\"}".getBytes(StandardCharsets.UTF_8);

    @BeforeAll
    static void start() {
        PARKING.start();
    }

    @AfterAll
    static void stop() {
        PARKING.stop();
        WATCHDOG.shutdownNow();
    }

    @BeforeEach
    void reset() {
        PARKING.resetAll();
    }

    /** "parking.invalid" ne postoji u DNS-u; jedino ga guard razrešava, na 127.0.0.1 */
    private static PinnedHttpSender sender(boolean allowPrivate) {
        WebhookTargetGuard guard = new WebhookTargetGuard(allowPrivate,
                host -> new InetAddress[]{InetAddress.getByName("127.0.0.1")});
        return new PinnedHttpSender(guard, WATCHDOG, (SSLSocketFactory) SSLSocketFactory.getDefault());
    }

    private static URI url(String path) {
        return URI.create("http://parking.invalid:" + PARKING.port() + path);
    }

    @Test
    void saljeNaAdresuKojuJeGuardRazresioSaOriginalnimHostom() {
        PARKING.stubFor(post(urlEqualTo("/hook?x=1")).willReturn(aResponse().withStatus(200)));

        PinnedHttpSender.Response r = sender(true).post(url("/hook?x=1"),
                Map.of("X-PSP-Event-Id", "e-1", "X-PSP-Signature", "t=1,v1=ab"), BODY, Duration.ofSeconds(2));

        assertThat(r.is2xx()).isTrue();
        PARKING.verify(postRequestedFor(urlEqualTo("/hook?x=1"))
                .withHeader("Host", equalTo("parking.invalid:" + PARKING.port()))
                .withHeader("Content-Type", equalTo("application/json"))
                .withHeader("X-PSP-Event-Id", equalTo("e-1"))
                .withHeader("X-PSP-Signature", equalTo("t=1,v1=ab"))
                .withRequestBody(equalTo("{\"status\":\"SUCCESS\"}")));
    }

    @Test
    void statusIPreusmerenjeSeNePrate() {
        PARKING.stubFor(post(urlEqualTo("/500")).willReturn(aResponse().withStatus(500)));
        PARKING.stubFor(post(urlEqualTo("/302")).willReturn(aResponse().withStatus(302)
                .withHeader("Location", "http://169.254.169.254/")));

        assertThat(sender(true).post(url("/500"), Map.of(), BODY, Duration.ofSeconds(2)).status()).isEqualTo(500);
        assertThat(sender(true).post(url("/302"), Map.of(), BODY, Duration.ofSeconds(2)).status()).isEqualTo(302);
        PARKING.verify(2, postRequestedFor(com.github.tomakehurst.wiremock.client.WireMock.anyUrl()));
    }

    @Test
    void ukupanRokPrekidaSporOdgovor() {
        PARKING.stubFor(post(urlEqualTo("/spor")).willReturn(aResponse().withStatus(200).withFixedDelay(3000)));

        long start = System.nanoTime();
        PinnedHttpSender.Response r = sender(true).post(url("/spor"), Map.of(), BODY, Duration.ofMillis(800));
        long ms = Duration.ofNanos(System.nanoTime() - start).toMillis();

        assertThat(r.status()).isEqualTo(-1);
        assertThat(r.error()).isEqualTo("timeout");
        assertThat(ms).isLessThan(2000);
    }

    @Test
    void bezDozvoleZaPrivatneAdreseNistaSeNeSalje() {
        PinnedHttpSender.Response r = sender(false).post(url("/hook"), Map.of(), BODY, Duration.ofSeconds(2));

        assertThat(r.error()).isEqualTo("nedozvoljena adresa");
        assertThat(PARKING.getAllServeEvents()).isEmpty();
    }

    @Test
    void zatvorenPortJeGreskaUKonekciji() {
        PinnedHttpSender.Response r = sender(true).post(URI.create("http://parking.invalid:1/hook"), Map.of(), BODY,
                Duration.ofSeconds(2));
        assertThat(r.status()).isEqualTo(-1);
        assertThat(r.error()).isIn("greška u konekciji", "timeout");
    }
}
