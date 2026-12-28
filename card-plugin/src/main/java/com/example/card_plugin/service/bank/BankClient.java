package com.example.card_plugin.service.bank;

import com.example.card_plugin.config.BankProperties;
import com.example.card_plugin.dto.bank.BankCreatePaymentRequest;
import com.example.card_plugin.dto.bank.BankCreatePaymentResponse;
import com.example.card_plugin.dto.bank.BankErrorBody;
import com.example.card_plugin.dto.bank.BankPaymentStatus;
import com.example.card_plugin.dto.bank.BankRefundRequest;
import com.example.card_plugin.dto.bank.BankRefundResponse;
import com.example.card_plugin.dto.bank.BankTransactionStatus;
import com.example.card_plugin.security.MtlsClientContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.http.HttpClient;
import java.time.Instant;
import java.util.Optional;

/**
 * HTTP klijent prema acquirer banci ({@code /bank/api/**}). Ne ponavlja pozive sam: to rade
 * pozivaoci (Core ponavlja init, reconciler ponavlja upit za status).
 * <p>
 * 4xx → {@link BankRejectedException} (definitivno), sve ostalo što nije uspeh →
 * {@link BankUnavailableException} (ishod nepoznat, sme da se ponovi).
 * <p>
 * Sa uključenim mTLS-om ({@link MtlsClientContext}) banka se zove samo preko HTTPS-a (mTLS port
 * banke, 9082), plugin šalje svoj klijentski sertifikat, a sertifikat banke mora biti od internog
 * CA-a i u njegovim nameConstraints.
 */
@Slf4j
@Component
public class BankClient {

    private final RestClient restClient;

    @Autowired
    public BankClient(BankProperties properties, ObjectProvider<MtlsClientContext> mtls) {
        this(properties, mtls.getIfAvailable());
    }

    /** @param mtls null kad je mTLS isključen (samo testovi) */
    public BankClient(BankProperties properties, MtlsClientContext mtls) {
        // HTTP/1.1: JDK klijent podrazumevano pokušava h2c upgrade, koji pri POST-u sa telom
        // puca ("Can't get stream 1") na serverima koji h2c ne podržavaju
        HttpClient.Builder builder = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.connectTimeout());
        if (mtls != null) {
            if (!properties.baseUrl().startsWith("https://")) {
                throw new IllegalStateException("Uz mTLS card.bank.base-url mora počinjati sa https://");
            }
            builder.sslContext(mtls.sslContext()).sslParameters(mtls.sslParameters());
        }
        HttpClient httpClient = builder.build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(properties.readTimeout());
        this.restClient = RestClient.builder()
                .baseUrl(properties.baseUrl())
                .requestFactory(factory)
                .build();
    }

    /** Nova forma u banci; isti merchantId + STAN + pspTimestamp vraća postojeću formu. */
    public BankCreatePaymentResponse createPaymentRequest(BankCreatePaymentRequest request) {
        try {
            BankCreatePaymentResponse response = restClient.post()
                    .uri("/bank/api/payment-requests")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(request)
                    .exchange((req, res) -> {
                        int status = res.getStatusCode().value();
                        if (status == 200 || status == 201) {
                            return res.bodyTo(BankCreatePaymentResponse.class);
                        }
                        if (res.getStatusCode().is4xxClientError()) {
                            throw new BankRejectedException(status, readMessage(res));
                        }
                        throw new BankUnavailableException("Banka je vratila HTTP " + status);
                    });
            if (response == null || response.paymentId() == null || response.paymentUrl() == null
                    || response.expiresAt() == null) {
                throw new BankUnavailableException("Banka je vratila nepotpun odgovor");
            }
            return response;
        } catch (RestClientException e) {
            throw new BankUnavailableException("Banka nije dostupna ili je odgovor neispravan", e);
        }
    }

    /**
     * Status plaćanja u banci po merchantId + STAN + pspTimestamp.
     *
     * @return prazno ako banka ne zna za zahtev (404)
     */
    public Optional<BankTransactionStatus> getTransactionStatus(String merchantId, String stan,
                                                                Instant pspTimestamp) {
        try {
            BankTransactionStatus response = restClient.get()
                    .uri(uri -> uri.path("/bank/api/transactions")
                            .queryParam("merchantId", merchantId)
                            .queryParam("stan", stan)
                            .queryParam("pspTimestamp", pspTimestamp.toString())
                            .build())
                    .accept(MediaType.APPLICATION_JSON)
                    .exchange((req, res) -> {
                        int status = res.getStatusCode().value();
                        if (status == 200) {
                            return res.bodyTo(BankTransactionStatus.class);
                        }
                        if (status == 404) {
                            return null;
                        }
                        if (res.getStatusCode().is4xxClientError()) {
                            throw new BankRejectedException(status, readMessage(res));
                        }
                        throw new BankUnavailableException("Banka je vratila HTTP " + status);
                    });
            if (response != null && response.status() == null) {
                throw new BankUnavailableException("Banka je vratila status bez vrednosti");
            }
            return Optional.ofNullable(response);
        } catch (RestClientException e) {
            throw new BankUnavailableException("Banka nije dostupna ili je odgovor neispravan", e);
        }
    }

    /**
     * Refundacija RESERVED transakcije na mTLS portu banke. Ponovljen poziv je idempotentan.
     *
     * @throws BankRejectedException 4xx (409 ako nije RESERVED)
     * @throws BankUnavailableException 5xx, timeout ili nepotpun odgovor
     */
    public BankRefundResponse refund(BankRefundRequest request) {
        try {
            BankRefundResponse response = restClient.post()
                    .uri("/bank/api/refunds")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(request)
                    .exchange((req, res) -> {
                        int status = res.getStatusCode().value();
                        if (status == 200) {
                            return res.bodyTo(BankRefundResponse.class);
                        }
                        if (res.getStatusCode().is4xxClientError()) {
                            throw new BankRejectedException(status, readMessage(res));
                        }
                        throw new BankUnavailableException("Banka je vratila HTTP " + status);
                    });
            if (response == null || response.status() != BankPaymentStatus.REFUNDED) {
                throw new BankUnavailableException("Banka je vratila nepotpun odgovor na refundaciju");
            }
            return response;
        } catch (RestClientException e) {
            throw new BankUnavailableException("Banka nije dostupna ili je odgovor neispravan", e);
        }
    }

    private static String readMessage(RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse res) {
        try {
            BankErrorBody body = res.bodyTo(BankErrorBody.class);
            return body == null ? null : body.message();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
