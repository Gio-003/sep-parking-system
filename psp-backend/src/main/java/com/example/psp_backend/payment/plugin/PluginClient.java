package com.example.psp_backend.payment.plugin;

import com.example.psp_backend.common.tls.OutboundTls;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Poziv plugina za init plaćanja, sa {@code X-Internal-Token}. Init je idempotentan po
 * {@code pspTransactionId}, pa se sme ponoviti.
 * <p>
 * JDK HttpClient je zaključan na HTTP/1.1: h2c upgrade na običnom http-u kvari telo POST-a
 * (isto kao u card-plugin-u). Token se nikad ne loguje.
 */
@Component
public class PluginClient {

    public static final String TOKEN_HEADER = "X-Internal-Token";
    private static final Logger log = LoggerFactory.getLogger(PluginClient.class);

    /** ishod poziva */
    public sealed interface InitOutcome {
    }

    public record Success(PluginInitResponse response) implements InitOutcome {
    }

    /** plugin je trajno odbio init (400, 409, 422): ponavljanje ne pomaže */
    public record Rejected(int status) implements InitOutcome {
    }

    /** plugin nedostupan, 5xx, timeout, pogrešna konfiguracija na PSP-u ili neispravan odgovor */
    public record Unavailable(String reason) implements InitOutcome {
    }

    private final PspPluginProperties plugins;
    private final RestClient rest;

    public PluginClient(PspPluginProperties plugins, OutboundTls tls,
                        @Value("${psp.plugin-client.connect-timeout:3s}") Duration connectTimeout,
                        @Value("${psp.plugin-client.read-timeout:20s}") Duration readTimeout) {
        this.plugins = plugins;
        HttpClient http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .sslContext(tls.context())
                .connectTimeout(connectTimeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(readTimeout);
        this.rest = RestClient.builder().requestFactory(factory).build();
    }

    /** da li je plugin za metodu podešen (URL i token) */
    public boolean isConfigured(String code) {
        PspPluginProperties.Plugin plugin = plugins.plugins().get(code.toUpperCase(Locale.ROOT));
        return plugin != null && plugin.hasToken();
    }

    public InitOutcome init(String code, PluginInitRequest request) {
        PspPluginProperties.Plugin plugin = plugins.plugins().get(code.toUpperCase(Locale.ROOT));
        if (plugin == null || !plugin.hasToken()) {
            return new Unavailable("plugin nije podešen");
        }
        try {
            PluginInitResponse response = rest.post()
                    .uri(plugin.url() + "/api/payments")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .header(TOKEN_HEADER, plugin.token())
                    .body(request)
                    .retrieve()
                    .body(PluginInitResponse.class);
            String problem = validate(request, response);
            if (problem != null) {
                log.error("Plugin {} je vratio neispravan odgovor na init {}: {}", code, request.pspTransactionId(), problem);
                return new Unavailable("neispravan odgovor plugina");
            }
            return new Success(response);
        } catch (RestClientResponseException e) {
            HttpStatusCode status = e.getStatusCode();
            int value = status.value();
            if (value == 400 || value == 409 || value == 422) {
                log.warn("Plugin {} je odbio init {} sa {}", code, request.pspTransactionId(), value);
                return new Rejected(value);
            }
            // 401/403 (token), 404 (pogrešan URL) i 5xx: greška na PSP-u ili privremena, ne kod kupca
            log.error("Plugin {} je vratio {} na init {}", code, value, request.pspTransactionId());
            return new Unavailable("HTTP " + value);
        } catch (RestClientException e) {
            log.error("Plugin {} nije dostupan za init {}: {}", code, request.pspTransactionId(), e.getClass().getSimpleName());
            return new Unavailable("nedostupan");
        }
    }

    private static String validate(PluginInitRequest request, PluginInitResponse response) {
        if (response == null) {
            return "prazno telo";
        }
        if (!request.pspTransactionId().equals(response.pspTransactionId())) {
            return "drugi pspTransactionId";
        }
        if (response.paymentId() == null || response.paymentId().isBlank() || response.paymentId().length() > 64) {
            return "paymentId";
        }
        if (!isHttpUrl(response.paymentUrl())) {
            return "paymentUrl";
        }
        if (response.stan() != null && response.stan().length() > 32) {
            return "stan";
        }
        return null;
    }

    private static boolean isHttpUrl(String value) {
        if (value == null || value.length() > 500) {
            return false;
        }
        try {
            URI uri = URI.create(value);
            return ("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) && uri.getHost() != null;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** ishod refundacije kod plugina */
    public sealed interface RefundOutcome {
    }

    public record Refunded(PluginPaymentStatus response) implements RefundOutcome {
    }

    public record RefundPending(PluginPaymentStatus response) implements RefundOutcome {
    }

    public record RefundRejected(int status) implements RefundOutcome {
    }

    public record RefundUnavailable(String reason) implements RefundOutcome {
    }

    /**
     * Refundacija SUCCESS plaćanja. 200 REFUNDED, 202 REFUND_PENDING, 409 plugin odbio,
     * ostalo privremeno.
     */
    public RefundOutcome refund(String code, UUID pspTransactionId) {
        PspPluginProperties.Plugin plugin = plugins.plugins().get(code.toUpperCase(Locale.ROOT));
        if (plugin == null || !plugin.hasToken()) {
            return new RefundUnavailable("plugin nije podešen");
        }
        try {
            return rest.post()
                    .uri(plugin.url() + "/api/payments/{id}/refund", pspTransactionId)
                    .accept(MediaType.APPLICATION_JSON)
                    .header(TOKEN_HEADER, plugin.token())
                    .exchange((req, res) -> {
                        int status = res.getStatusCode().value();
                        if (status == 200 || status == 202) {
                            PluginPaymentStatus body = res.bodyTo(PluginPaymentStatus.class);
                            if (body == null || !pspTransactionId.equals(body.pspTransactionId())
                                    || body.status() == null) {
                                return new RefundUnavailable("neispravan odgovor plugina");
                            }
                            if (status == 200 && "REFUNDED".equals(body.status())) {
                                return new Refunded(body);
                            }
                            if (status == 202 && "REFUND_PENDING".equals(body.status())) {
                                return new RefundPending(body);
                            }
                            return new RefundUnavailable("neispravan odgovor plugina");
                        }
                        if (status == 409) {
                            return new RefundRejected(status);
                        }
                        log.error("Plugin {} je vratio {} na refundaciju {}", code, status, pspTransactionId);
                        return new RefundUnavailable("HTTP " + status);
                    });
        } catch (RestClientException e) {
            log.error("Plugin {} nije dostupan za refundaciju {}: {}", code, pspTransactionId,
                    e.getClass().getSimpleName());
            return new RefundUnavailable("nedostupan");
        }
    }

    /**
     * Upit statusa plaćanja kod plugina (kad Core ne dobije (b)). Prazno ako plugin nije
     * podešen, ne zna za plaćanje, ne odgovori ili vrati neispravno telo.
     */
    public Optional<PluginPaymentStatus> status(String code, UUID pspTransactionId) {
        PspPluginProperties.Plugin plugin = plugins.plugins().get(code.toUpperCase(Locale.ROOT));
        if (plugin == null || !plugin.hasToken()) {
            return Optional.empty();
        }
        try {
            PluginPaymentStatus response = rest.get()
                    .uri(plugin.url() + "/api/payments/{id}", pspTransactionId)
                    .accept(MediaType.APPLICATION_JSON)
                    .header(TOKEN_HEADER, plugin.token())
                    .retrieve()
                    .body(PluginPaymentStatus.class);
            if (response == null || !pspTransactionId.equals(response.pspTransactionId()) || response.status() == null) {
                log.error("Plugin {} je vratio neispravan status za {}", code, pspTransactionId);
                return Optional.empty();
            }
            return Optional.of(response);
        } catch (RestClientResponseException e) {
            log.warn("Plugin {} je na upit statusa {} vratio {}", code, pspTransactionId, e.getStatusCode().value());
            return Optional.empty();
        } catch (RestClientException e) {
            log.warn("Plugin {} nije dostupan za upit statusa {}: {}", code, pspTransactionId, e.getClass().getSimpleName());
            return Optional.empty();
        }
    }
}
