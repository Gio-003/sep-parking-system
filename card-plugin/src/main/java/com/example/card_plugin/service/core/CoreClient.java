package com.example.card_plugin.service.core;

import com.example.card_plugin.config.CoreProperties;
import com.example.card_plugin.config.InternalAuthProperties;
import com.example.card_plugin.dto.core.CoreStatusNotification;
import com.example.card_plugin.model.CoreNotifyResult;
import com.example.card_plugin.security.InternalTokenFilter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.http.HttpClient;
import java.util.Optional;
import java.util.UUID;

/**
 * HTTP klijent prema PSP Core-u. Jedan poziv, bez ponavljanja (to radi {@link CoreNotifier}).
 * Šalje isti {@code X-Internal-Token} koji Core šalje pluginu (KT1; za KO mTLS).
 */
@Slf4j
@Component
public class CoreClient {

    static final String STATUS_PATH = "/api/internal/transactions/{pspTransactionId}/status";

    private final RestClient restClient;

    public CoreClient(CoreProperties properties, InternalAuthProperties auth) {
        // HTTP/1.1 iz istog razloga kao u BankClient-u (h2c upgrade)
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.connectTimeout())
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(properties.readTimeout());
        this.restClient = RestClient.builder()
                .baseUrl(properties.baseUrl())
                .requestFactory(factory)
                .defaultHeader(InternalTokenFilter.HEADER, auth.internalToken())
                .build();
    }

    /**
     * Šalje završni status Core-u.
     *
     * @return definitivan odgovor Core-a (2xx, 409, 404), ili prazno ako vredi pokušati ponovo
     *         (5xx, timeout, nedostupan, 401/403 zbog pogrešne konfiguracije tokena)
     */
    public Optional<CoreNotifyResult> sendStatus(UUID pspTransactionId, CoreStatusNotification notification) {
        try {
            return restClient.post()
                    .uri(STATUS_PATH, pspTransactionId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(notification)
                    .exchange((req, res) -> {
                        int status = res.getStatusCode().value();
                        if (res.getStatusCode().is2xxSuccessful()) {
                            return Optional.of(CoreNotifyResult.ACCEPTED);
                        }
                        if (status == 409) {
                            return Optional.of(CoreNotifyResult.CONFLICT);
                        }
                        if (status == 404) {
                            return Optional.of(CoreNotifyResult.NOT_FOUND);
                        }
                        if (status == 401 || status == 403) {
                            log.error("Core je odbio X-Internal-Token (HTTP {}); proveriti PSP_INTERNAL_TOKEN", status);
                        } else {
                            log.warn("Status {} za Core: HTTP {}", pspTransactionId, status);
                        }
                        return Optional.<CoreNotifyResult>empty();
                    });
        } catch (RestClientException e) {
            log.warn("Status {} za Core: Core nije dostupan ({})", pspTransactionId, e.getMessage());
            return Optional.empty();
        }
    }
}
