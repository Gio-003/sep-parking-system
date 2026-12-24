package com.example.psp_backend.payment.webhook;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;

/**
 * {@code X-PSP-Signature: t=<unix>,v1=<hex HMAC-SHA256(tajna, t + "." + telo)>}
 * (docs/parking-psp-api.md, "Provera potpisa"). Telo su tačno bajtovi koji se šalju.
 */
public final class WebhookSigner {

    public static final String SIGNATURE_HEADER = "X-PSP-Signature";
    public static final String EVENT_ID_HEADER = "X-PSP-Event-Id";

    private WebhookSigner() {
    }

    public static String signature(String secret, long unixSeconds, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update((unixSeconds + ".").getBytes(StandardCharsets.UTF_8));
            return "t=" + unixSeconds + ",v1=" + HexFormat.of().formatHex(mac.doFinal(body));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 nije dostupan", e);
        }
    }
}
