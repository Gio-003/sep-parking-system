package com.example.acquirer_bank.service;

import com.example.acquirer_bank.config.PspProperties;
import com.example.acquirer_bank.dto.BankCallback;
import com.example.acquirer_bank.security.MtlsClientContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * Šalje PSP-u (card-plugin) ishod plaćanja. Poziva se tek pošto je ishod commit-ovan u bazu,
 * asinhrono, da odgovor kupcu ne čeka PSP. Ako ni posle {@code callbackMaxAttempts} pokušaja
 * PSP ne odgovori, odustaje: PSP stanje dobija upitom za status (GET /bank/api/transactions).
 * <p>
 * Sa uključenim mTLS-om ({@link MtlsClientContext}) callback ide samo preko HTTPS-a, banka šalje
 * svoj klijentski sertifikat, a sertifikat PSP-a mora biti od internog CA-a i u njegovim
 * nameConstraints.
 */
@Slf4j
@Component
public class PspCallbackClient {

    private final RestClient restClient;
    private final PspProperties properties;

    @Autowired
    public PspCallbackClient(PspProperties properties, ObjectProvider<MtlsClientContext> mtls) {
        this(properties, mtls.getIfAvailable());
    }

    /** @param mtls null kad je mTLS isključen (samo testovi) */
    public PspCallbackClient(PspProperties properties, MtlsClientContext mtls) {
        this.properties = properties;
        // HTTP/1.1: JDK klijent preko običnog HTTP-a podrazumevano pokušava h2c upgrade,
        // koji pri POST-u sa telom puca na serverima koji h2c ne podržavaju
        HttpClient.Builder builder = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.callbackTimeout());
        if (mtls != null) {
            if (!properties.callbackUrl().startsWith("https://")) {
                throw new IllegalStateException("Uz mTLS bank.psp.callback-url mora počinjati sa https://");
            }
            builder.sslContext(mtls.sslContext()).sslParameters(mtls.sslParameters());
        }
        HttpClient httpClient = builder.build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.callbackTimeout());
        this.restClient = RestClient.builder().requestFactory(requestFactory).build();
    }

    @Async
    public void send(BankCallback callback) {
        Duration backoff = properties.callbackBackoff();
        int maxAttempts = properties.callbackMaxAttempts();
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                restClient.post()
                        .uri(properties.callbackUrl())
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(callback)
                        .retrieve()
                        .toBodilessEntity();
                log.info("Callback PSP-u poslat: payment {} status {} (pokušaj {})",
                        callback.paymentId(), callback.status(), attempt);
                return;
            } catch (RestClientException e) {
                log.warn("Callback PSP-u nije uspeo: payment {} (pokušaj {}/{}): {}",
                        callback.paymentId(), attempt, maxAttempts, e.getMessage());
            }
            if (attempt < maxAttempts) {
                if (!sleep(backoff)) {
                    break;
                }
                backoff = backoff.multipliedBy(2);
            }
        }
        log.error("Odustajem od callback-a za payment {} (status {}); PSP mora da pita za status",
                callback.paymentId(), callback.status());
    }

    private static boolean sleep(Duration duration) {
        try {
            Thread.sleep(duration.toMillis());
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
