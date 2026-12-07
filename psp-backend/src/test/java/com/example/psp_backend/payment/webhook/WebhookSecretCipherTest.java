package com.example.psp_backend.payment.webhook;

import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WebhookSecretCipherTest {

    private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);
    private static final String OTHER_KEY = Base64.getEncoder().encodeToString("x".repeat(32).getBytes());

    private final WebhookSecretCipher cipher = new WebhookSecretCipher(KEY);

    @Test
    void sifrujeIDesifruje() {
        String enc = cipher.encrypt("whsec_tajna", 7);
        assertThat(enc).startsWith("v1:").doesNotContain("whsec_tajna");
        assertThat(cipher.decrypt(enc, 7)).isEqualTo("whsec_tajna");
    }

    @Test
    void svakoSifrovanjeImaNovIv() {
        assertThat(cipher.encrypt("isto", 7)).isNotEqualTo(cipher.encrypt("isto", 7));
    }

    @Test
    void sifratDrugogKlijentaIzmenjenSifratIDrugiKljucNeProlaze() {
        String enc = cipher.encrypt("whsec_tajna", 7);

        assertThatThrownBy(() -> cipher.decrypt(enc, 8)).isInstanceOf(IllegalStateException.class);

        byte[] raw = Base64.getDecoder().decode(enc.substring(3));
        raw[raw.length - 1] ^= 1;
        String tampered = "v1:" + Base64.getEncoder().encodeToString(raw);
        assertThatThrownBy(() -> cipher.decrypt(tampered, 7)).isInstanceOf(IllegalStateException.class);

        assertThatThrownBy(() -> new WebhookSecretCipher(OTHER_KEY).decrypt(enc, 7))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cipher.decrypt("v0:abc", 7)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cipher.decrypt("v1:%%%", 7)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cipher.decrypt("v1:AAAA", 7)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void bezKljucaNijePodesenINeSifruje() {
        WebhookSecretCipher none = new WebhookSecretCipher("");
        assertThat(none.isConfigured()).isFalse();
        assertThat(cipher.isConfigured()).isTrue();
        assertThatThrownBy(() -> none.encrypt("x", 1)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void pogresanKljucZaustavljaStart() {
        assertThatThrownBy(() -> new WebhookSecretCipher("nije base64 !"))
                .hasMessageContaining("base64");
        assertThatThrownBy(() -> new WebhookSecretCipher(Base64.getEncoder().encodeToString(new byte[16])))
                .hasMessageContaining("32 bajta");
    }
}
