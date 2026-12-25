package com.example.paypal_plugin.config;

import com.example.paypal_plugin.security.CaNameConstraints;
import com.example.paypal_plugin.security.MtlsClientContext;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.ssl.SslBundle;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * TLS kontekst za pozive banci (vidi {@link MtlsProperties}). Isključuje se samo sa
 * {@code paypal.mtls.enabled=false} (testovi); kad je uključen, aplikacija ne startuje bez ispravnog
 * SSL bundle-a.
 */
@Configuration
@ConditionalOnBooleanProperty(name = "paypal.mtls.enabled", matchIfMissing = true)
public class MtlsConfig {

    @Bean
    public CaNameConstraints caNameConstraints(SslBundles sslBundles, MtlsProperties properties) {
        return CaNameConstraints.fromTrustStore(bundle(sslBundles, properties).getStores().getTrustStore());
    }

    @Bean
    public MtlsClientContext mtlsClientContext(SslBundles sslBundles, MtlsProperties properties,
                                               CaNameConstraints constraints) {
        return MtlsClientContext.from(bundle(sslBundles, properties), constraints);
    }

    private static SslBundle bundle(SslBundles sslBundles, MtlsProperties properties) {
        SslBundle bundle = sslBundles.getBundle(properties.bundle());
        if (bundle.getStores().getKeyStore() == null || bundle.getStores().getTrustStore() == null) {
            throw new IllegalStateException("SSL bundle " + properties.bundle() + " mora imati keystore i truststore");
        }
        return bundle;
    }
}
