package com.example.psp_backend.payment.plugin;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.net.URI;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Plugin-i za načine plaćanja: {@code psp.plugins.<kod>.url} i {@code psp.plugins.<kod>.token},
 * npr. {@code psp.plugins.card.*}. Ključ mape je kod metode iz {@code PaymentMethod.code}
 * (velika/mala slova nisu bitna).
 * <p>
 * {@code token} je zajednička tajna sa plugin-om ({@code X-Internal-Token}) u oba smera.
 * Opciona je, da psp-backend može da se pokrene i bez {@code .env} (npr. samo za dashboard);
 * plugin bez tokena ne može da pozove /api/internal/**.
 */
@ConfigurationProperties("psp")
public record PspPluginProperties(@DefaultValue Map<String, Plugin> plugins) {

    static final int MIN_TOKEN_LENGTH = 32;

    public record Plugin(String url, String token) {

        public boolean hasToken() {
            return token != null && !token.isBlank();
        }
    }

    public PspPluginProperties {
        plugins.forEach((code, plugin) -> {
            if (plugin == null || plugin.url() == null || !isHttpUrl(plugin.url())) {
                throw new IllegalStateException(
                        "psp.plugins." + code + ".url mora biti apsolutna http(s) adresa");
            }
            if (plugin.hasToken() && plugin.token().length() < MIN_TOKEN_LENGTH) {
                throw new IllegalStateException(
                        "psp.plugins." + code + ".token mora imati bar " + MIN_TOKEN_LENGTH + " karaktera");
            }
        });
        plugins = plugins.entrySet().stream().collect(Collectors.toUnmodifiableMap(
                e -> e.getKey().toUpperCase(Locale.ROOT), Map.Entry::getValue));
    }

    private static boolean isHttpUrl(String value) {
        try {
            URI uri = URI.create(value);
            return ("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))
                    && uri.getHost() != null;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
