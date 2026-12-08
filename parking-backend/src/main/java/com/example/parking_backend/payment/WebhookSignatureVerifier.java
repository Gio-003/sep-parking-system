package com.example.parking_backend.payment;

import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;

/**
 * Provera {@code X-PSP-Signature: t=<unix>,v1=<hex>} (docs/parking-psp-api.md, "Provera potpisa"):
 * {@code v1 = HMAC-SHA256(tajna, t + "." + telo)} nad sirovim bajtovima tela, pre parsiranja.
 * {@code t} sme da odstupa od trenutnog vremena najviše {@code signatureTolerance} (zaštita od
 * ponovnog slanja starog zahteva), a poređenje je u konstantnom vremenu.
 */
@Component
public class WebhookSignatureVerifier {

    private static final int MAX_HEADER_LENGTH = 512;

    private final PspProperties properties;
    private final Clock clock;

    public WebhookSignatureVerifier(PspProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    /** Prazno ako je potpis ispravan, inače razlog (samo za log, ne ide pošiljaocu). */
    public Optional<String> problem(String header, byte[] body) {
        if (!properties.hasWebhookSecret()) {
            return Optional.of("tajna za webhook nije podešena (PARKING_PSP_WEBHOOK_SECRET)");
        }
        if (header == null || header.isBlank() || header.length() > MAX_HEADER_LENGTH) {
            return Optional.of("nedostaje ili je neispravno zaglavlje X-PSP-Signature");
        }
        Map<String, String> parts = new HashMap<>();
        for (String part : header.split(",")) {
            String[] kv = part.split("=", 2);
            if (kv.length == 2) {
                parts.putIfAbsent(kv[0].trim(), kv[1].trim());
            }
        }
        String t = parts.get("t");
        String v1 = parts.get("v1");
        if (t == null || v1 == null || !t.matches("\\d{1,12}")) {
            return Optional.of("neispravno zaglavlje X-PSP-Signature");
        }
        long skew = Math.abs(clock.instant().getEpochSecond() - Long.parseLong(t));
        if (skew > properties.signatureTolerance().toSeconds()) {
            return Optional.of("t odstupa " + skew + " s od trenutnog vremena");
        }
        byte[] expected = HexFormat.of().formatHex(hmac(t, body)).getBytes(StandardCharsets.US_ASCII);
        if (!MessageDigest.isEqual(expected, v1.getBytes(StandardCharsets.US_ASCII))) {
            return Optional.of("potpis se ne poklapa");
        }
        return Optional.empty();
    }

    private byte[] hmac(String t, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(properties.webhookSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update((t + ".").getBytes(StandardCharsets.UTF_8));
            return mac.doFinal(body);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 nije dostupan", e);
        }
    }
}
