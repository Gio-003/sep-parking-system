package com.example.paypal_plugin.service.paypal;

import com.example.paypal_plugin.config.PayPalProperties;
import com.example.paypal_plugin.model.PayPalPayment;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * PayPal REST (Orders v2). Namerno koristi podrazumevani JDK truststore (javni CA), a ne interni
 * SSL bundle plugina.
 */
@Component
public class PayPalClient {

    private static final String REQUEST_ID = "PayPal-Request-Id";

    private record Token(@JsonProperty("access_token") String accessToken,
                         @JsonProperty("expires_in") long expiresIn) {
    }

    private final PayPalProperties properties;
    private final Clock clock;
    private final RestClient rest;

    private String token;
    private Instant tokenExpiresAt = Instant.EPOCH;

    public PayPalClient(PayPalProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        HttpClient http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.connectTimeout())
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(properties.readTimeout());
        this.rest = RestClient.builder().baseUrl(properties.baseUrl()).requestFactory(factory).build();
    }

    public PayPalOrder createOrder(PayPalPayment p) {
        Map<String, Object> unit = new LinkedHashMap<>();
        unit.put("custom_id", p.getPspTransactionId().toString());
        unit.put("amount", Map.of(
                "currency_code", p.getPayCurrency(),
                "value", p.getPayAmount().setScale(2).toPlainString()));
        if (p.getPayeeMerchantId() != null) {
            unit.put("payee", Map.of("merchant_id", p.getPayeeMerchantId()));
        }
        Map<String, Object> context = Map.of(
                "user_action", "PAY_NOW",
                "shipping_preference", "NO_SHIPPING",
                "return_url", properties.publicUrl() + "/paypal/return",
                "cancel_url", properties.publicUrl() + "/paypal/cancel");
        Map<String, Object> body = Map.of(
                "intent", "CAPTURE",
                "purchase_units", List.of(unit),
                "payment_source", Map.of("paypal", Map.of("experience_context", context)));

        return call(() -> rest.post()
                .uri("/v2/checkout/orders")
                .header("Authorization", "Bearer " + accessToken())
                .header(REQUEST_ID, "create-" + p.getPspTransactionId())
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(PayPalOrder.class));
    }

    public PayPalOrder getOrder(String orderId) {
        return call(() -> rest.get()
                .uri("/v2/checkout/orders/{id}", orderId)
                .header("Authorization", "Bearer " + accessToken())
                .retrieve()
                .body(PayPalOrder.class));
    }

    /** Idempotentno po PayPal-Request-Id */
    public PayPalOrder capture(PayPalPayment p) {
        return call(() -> rest.post()
                .uri("/v2/checkout/orders/{id}/capture", p.getOrderId())
                .header("Authorization", "Bearer " + accessToken())
                .header(REQUEST_ID, "capture-" + p.getPspTransactionId())
                .header("Prefer", "return=representation")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{}")
                .retrieve()
                .body(PayPalOrder.class));
    }

    private synchronized String accessToken() {
        if (token != null && clock.instant().isBefore(tokenExpiresAt)) {
            return token;
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        Token response = rest.post()
                .uri("/v1/oauth2/token")
                .headers(h -> h.setBasicAuth(properties.clientId(), properties.clientSecret()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .onStatus(s -> s.isError(), (req, res) -> {
                    // 503 za pozivaoca: pogrešni kredencijali nisu greška kupca
                    throw new PayPalException(503, "");
                })
                .body(Token.class);
        if (response == null || response.accessToken() == null) {
            throw new PayPalException(503, "");
        }
        token = response.accessToken();
        tokenExpiresAt = clock.instant().plusSeconds(Math.max(0, response.expiresIn() - 60));
        return token;
    }

    private synchronized void forgetToken() {
        token = null;
    }

    private PayPalOrder call(Supplier<PayPalOrder> request) {
        try {
            PayPalOrder order = request.get();
            if (order == null || order.id() == null) {
                throw new PayPalException(0, "");
            }
            return order;
        } catch (org.springframework.web.client.RestClientResponseException e) {
            if (e.getStatusCode().value() == 401) {
                forgetToken();
            }
            throw new PayPalException(e.getStatusCode().value(), e.getResponseBodyAsString());
        } catch (RestClientException e) {
            throw new PayPalException(0, "");
        }
    }
}
