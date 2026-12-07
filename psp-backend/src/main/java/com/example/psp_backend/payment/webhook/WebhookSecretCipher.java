package com.example.psp_backend.payment.webhook;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * AES-256-GCM šifrovanje webhook tajni ({@code ClientWebhook.secretEnc}). Ključ je
 * {@code psp.webhook.key} (base64, 32 bajta) iz {@code PSP_WEBHOOK_KEY} u .env.
 * <p>
 * Ključ je opcion, da dashboard radi i bez .env; bez njega se tajna ne može ni napraviti ni
 * pročitati ({@link #isConfigured()}). Pogrešan ključ (nije base64 ili nije 32 bajta) zaustavlja
 * start.
 * <p>
 * Zapis: {@code v1:} + base64(IV od 12 bajtova + šifrat sa tagom). AAD je ID klijenta, pa šifrat
 * prepisan u red drugog klijenta ne može da se dešifruje.
 */
@Component
public class WebhookSecretCipher {

    private static final String PREFIX = "v1:";
    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;

    private final SecretKey key;
    private final SecureRandom random = new SecureRandom();

    public WebhookSecretCipher(@Value("${psp.webhook.key:}") String base64Key) {
        this.key = parseKey(base64Key);
    }

    static SecretKey parseKey(String base64Key) {
        if (base64Key == null || base64Key.isBlank()) {
            return null;
        }
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(base64Key.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("psp.webhook.key (PSP_WEBHOOK_KEY) mora biti base64");
        }
        if (raw.length != 32) {
            throw new IllegalStateException("psp.webhook.key (PSP_WEBHOOK_KEY) mora imati tačno 32 bajta (AES-256)");
        }
        return new SecretKeySpec(raw, "AES");
    }

    public boolean isConfigured() {
        return key != null;
    }

    public String encrypt(String plaintext, long clientId) {
        requireKey();
        try {
            byte[] iv = new byte[IV_LENGTH];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(aad(clientId));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            return PREFIX + Base64.getEncoder().encodeToString(
                    ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Šifrovanje webhook tajne nije uspelo", e);
        }
    }

    public String decrypt(String stored, long clientId) {
        requireKey();
        if (stored == null || !stored.startsWith(PREFIX)) {
            throw new IllegalStateException("Nepoznat format šifrovane webhook tajne");
        }
        try {
            byte[] all = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
            if (all.length <= IV_LENGTH) {
                throw new IllegalStateException("Neispravna šifrovana webhook tajna");
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, all, 0, IV_LENGTH));
            cipher.updateAAD(aad(clientId));
            return new String(cipher.doFinal(all, IV_LENGTH, all.length - IV_LENGTH), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            // pogrešan ključ, izmenjen šifrat ili tuđ red; detalji ne idu dalje
            throw new IllegalStateException("Webhook tajna ne može da se dešifruje");
        }
    }

    private void requireKey() {
        if (key == null) {
            throw new IllegalStateException("psp.webhook.key (PSP_WEBHOOK_KEY) nije podešen");
        }
    }

    private static byte[] aad(long clientId) {
        return ("client_webhook:" + clientId).getBytes(StandardCharsets.US_ASCII);
    }
}
