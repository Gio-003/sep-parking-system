package com.example.psp_backend.payment.plugin;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.net.URI;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Plugin-i za načine plaćanja: {@code psp.plugins.<kod>.url}, npr. {@code psp.plugins.card.url}.
 * Ključ mape je kod metode iz {@code PaymentMethod.code} (velika/mala slova nisu bitna).
 */
@ConfigurationProperties("psp")
public record PspPluginProperties(@DefaultValue Map<String, Plugin> plugins) {

    public record Plugin(String url) {
    }

    public PspPluginProperties {
        plugins.forEach((code, plugin) -> {
            if (plugin == null || plugin.url() == null || !isHttpUrl(plugin.url())) {
                throw new IllegalStateException(
                        "psp.plugins." + code + ".url mora biti apsolutna http(s) adresa");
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
