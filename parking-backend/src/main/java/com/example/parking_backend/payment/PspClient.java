package com.example.parking_backend.payment;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.http.HttpClient;

/**
 * HTTP klijent prema PSP-u: init transakcije i upit statusa, sa {@code X-Merchant-Id} i
 * {@code X-Api-Key}. Jedan poziv, bez ponavljanja (init je kod PSP-a idempotentan po
 * merchantOrderId, pa ponavljanje radi pozivalac). API ključ se nikad ne loguje.
 * <p>
 * JDK HttpClient je zaključan na HTTP/1.1, isto kao u card-plugin-u i psp-backend-u (h2c upgrade
 * na običnom http-u kvari telo POST-a). Preusmerenja se ne prate.
 */
@Slf4j
@Component
public class PspClient {

    static final String MERCHANT_HEADER = "X-Merchant-Id";
    static final String API_KEY_HEADER = "X-Api-Key";
    static final String TRANSACTIONS_PATH = "/api/v1/transactions";

    /** ishod init-a */
    public sealed interface InitOutcome {
    }

    /** 201 (nova) ili 200 (ista transakcija kao ranije) */
    public record Initiated(PspTransaction transaction) implements InitOutcome {
    }

    /** PSP je trajno odbio zahtev (400, 401, 409): ponavljanje ne pomaže */
    public record Rejected(int status, String reason) implements InitOutcome {
    }

    /** PSP nedostupan, 5xx, timeout ili neispravan odgovor: sme se ponoviti */
    public record Unavailable(String reason) implements InitOutcome {
    }

    /** ishod upita statusa */
    public sealed interface StatusOutcome {
    }

    public record Found(PspTransaction transaction) implements StatusOutcome {
    }

    /** PSP ne zna za ovu porudžbinu (404) */
    public record NotFound() implements StatusOutcome {
    }

    public record StatusUnavailable(String reason) implements StatusOutcome {
    }

    private final PspProperties properties;
    private final RestClient rest;

    public PspClient(PspProperties properties, SslBundles sslBundles) {
        this.properties = properties;
        HttpClient.Builder builder = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER);
        if (properties.sslBundle() != null && !properties.sslBundle().isBlank()) {
            // PSP je na https-u sa sertifikatom internog CA-a
            builder.sslContext(sslBundles.getBundle(properties.sslBundle()).createSslContext());
        }
        HttpClient http = builder.build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(properties.readTimeout());
        this.rest = RestClient.builder().baseUrl(properties.baseUrl()).requestFactory(factory).build();
    }

    public InitOutcome init(PspInitRequest request) {
        if (!properties.hasCredentials()) {
            return new Unavailable("PSP pristupni podaci nisu podešeni (PARKING_PSP_MERCHANT_ID, PARKING_PSP_API_KEY)");
        }
        try {
            return rest.post()
                    .uri(TRANSACTIONS_PATH)
                    .header(MERCHANT_HEADER, properties.merchantId())
                    .header(API_KEY_HEADER, properties.apiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .exchange((req, res) -> {
                        HttpStatusCode status = res.getStatusCode();
                        if (status.value() == 200 || status.value() == 201) {
                            PspTransaction body = res.bodyTo(PspTransaction.class);
                            if (body == null || body.pspTransactionId() == null || body.paymentPageUrl() == null) {
                                return new Unavailable("PSP je vratio nepotpun odgovor");
                            }
                            return new Initiated(body);
                        }
                        if (status.value() == 400 || status.value() == 401 || status.value() == 409) {
                            if (status.value() == 401) {
                                log.error("PSP je odbio pristupne podatke (401); proveriti PARKING_PSP_MERCHANT_ID i PARKING_PSP_API_KEY");
                            }
                            return new Rejected(status.value(), "PSP je odbio zahtev (HTTP " + status.value() + ")");
                        }
                        return new Unavailable("PSP je vratio HTTP " + status.value());
                    });
        } catch (RestClientException e) {
            return new Unavailable("PSP nije dostupan (" + e.getClass().getSimpleName() + ")");
        }
    }

    /** Upit statusa po ID-u porudžbine (usklađivanje kad webhook kasni). */
    public StatusOutcome status(String merchantOrderId) {
        return statusBy("merchantOrderId", merchantOrderId);
    }

    /**
     * Upit statusa po GLOBAL_TRANSACTION_ID-u banke (spec, tačka 6b): provera plaćanja aktivne
     * sesije, nezavisno od podataka porudžbine u parkingu.
     */
    public StatusOutcome statusByGlobalTransactionId(String globalTransactionId) {
        return statusBy("globalTransactionId", globalTransactionId);
    }

    private StatusOutcome statusBy(String parameter, String value) {
        if (!properties.hasCredentials()) {
            return new StatusUnavailable("PSP pristupni podaci nisu podešeni");
        }
        try {
            return rest.get()
                    .uri(uri -> uri.path(TRANSACTIONS_PATH).queryParam(parameter, value).build())
                    .header(MERCHANT_HEADER, properties.merchantId())
                    .header(API_KEY_HEADER, properties.apiKey())
                    .exchange((req, res) -> {
                        int status = res.getStatusCode().value();
                        if (status == 200) {
                            PspTransaction body = res.bodyTo(PspTransaction.class);
                            return body == null || body.status() == null
                                    ? new StatusUnavailable("PSP je vratio nepotpun odgovor")
                                    : new Found(body);
                        }
                        if (status == 404) {
                            return new NotFound();
                        }
                        return new StatusUnavailable("PSP je vratio HTTP " + status);
                    });
        } catch (RestClientException e) {
            return new StatusUnavailable("PSP nije dostupan (" + e.getClass().getSimpleName() + ")");
        }
    }
}
