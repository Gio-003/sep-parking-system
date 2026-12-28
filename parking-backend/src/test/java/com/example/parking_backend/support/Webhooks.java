package com.example.parking_backend.support;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

/** Potpis webhook-a kao u psp-backend-u ({@code WebhookSigner}), za testove. */
public final class Webhooks {

    public static final String SECRET = "whsec_test_0123456789abcdef";

    private Webhooks() {
    }

    public static String signature(String secret, long unixSeconds, String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update((unixSeconds + ".").getBytes(StandardCharsets.UTF_8));
            return "t=" + unixSeconds + ",v1="
                    + HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static String event(String eventId, String merchantOrderId, String pspTransactionId, String status,
                               String amount, String currency) {
        boolean outcome = status.equals("SUCCESS") || status.equals("FAILED") || status.equals("ERROR")
                || status.equals("REFUNDED");
        return """
                {"eventId":"%s","eventType":"transaction.status","pspTransactionId":"%s","merchantOrderId":"%s",\
                "status":"%s","amount":%s,"currency":"%s","paymentMethod":"CARD","globalTransactionId":%s,\
                "acquirerTimestamp":%s,"occurredAt":"2026-12-02T10:01:05.412000Z"}"""
                .formatted(eventId, pspTransactionId, merchantOrderId, status, amount, currency,
                        outcome ? "\"9d2e5f1a-0000-4000-8000-000000000001\"" : "null",
                        outcome ? "\"2026-12-02T10:01:05Z\"" : "null");
    }
}
