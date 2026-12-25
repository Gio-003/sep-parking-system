package com.example.paypal_plugin.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** TLS prema PSP Core-u: ključ plugina i interni CA. PayPal pozivi ga ne koriste. */
@ConfigurationProperties(prefix = "paypal.mtls")
public record MtlsProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("plugin") String bundle) {

    public MtlsProperties {
        if (enabled && (bundle == null || bundle.isBlank())) {
            throw new IllegalStateException("Nije podešen paypal.mtls.bundle");
        }
    }
}
