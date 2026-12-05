package com.example.acquirer_bank.config;

import com.example.acquirer_bank.security.CaNameConstraints;
import com.example.acquirer_bank.security.ClientCertificateFilter;
import com.example.acquirer_bank.security.MtlsClientContext;
import com.example.acquirer_bank.security.MtlsConnector;
import com.example.acquirer_bank.security.PortRoutingFilter;
import org.apache.catalina.connector.Connector;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.ssl.SslBundle;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.boot.tomcat.SslConnectorCustomizer;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.Ssl;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

import java.time.Clock;
import java.util.Map;

/**
 * mTLS za {@code /bank/api/**} (vidi {@link MtlsProperties}): dodatni Tomcat connector sa
 * obaveznim klijentskim sertifikatom, filteri koji razdvajaju portove i proveravaju klijenta,
 * i TLS kontekst za callback ka PSP-u.
 * <p>
 * Isključuje se samo sa {@code bank.mtls.enabled=false} (testovi bez pravog servera). Kad je
 * uključen, aplikacija ne startuje bez ispravnog SSL bundle-a.
 */
@Configuration
@ConditionalOnBooleanProperty(name = "bank.mtls.enabled", matchIfMissing = true)
public class MtlsConfig {

    private static final Log LOG = LogFactory.getLog(MtlsConfig.class);

    @Bean
    public CaNameConstraints caNameConstraints(SslBundles sslBundles, MtlsProperties properties) {
        return CaNameConstraints.fromTrustStore(bundle(sslBundles, properties).getStores().getTrustStore());
    }

    @Bean
    public MtlsConnector mtlsConnector(SslBundles sslBundles, MtlsProperties properties) {
        Connector connector = new Connector(TomcatServletWebServerFactory.DEFAULT_PROTOCOL);
        connector.setPort(properties.port());
        new SslConnectorCustomizer(LOG, connector, Ssl.ClientAuth.NEED)
                .customize(bundle(sslBundles, properties), Map.of());
        return new MtlsConnector(connector);
    }

    @Bean
    public WebServerFactoryCustomizer<TomcatServletWebServerFactory> mtlsConnectorCustomizer(MtlsConnector mtls) {
        return factory -> factory.addAdditionalConnectors(mtls.connector());
    }

    @Bean
    public FilterRegistrationBean<PortRoutingFilter> portRoutingFilter(MtlsConnector mtls, Clock clock) {
        FilterRegistrationBean<PortRoutingFilter> registration =
                new FilterRegistrationBean<>(new PortRoutingFilter(mtls, clock));
        registration.setName("portRoutingFilter");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<ClientCertificateFilter> clientCertificateFilter(
            MtlsConnector mtls, CaNameConstraints constraints, MtlsProperties properties, Clock clock) {
        FilterRegistrationBean<ClientCertificateFilter> registration = new FilterRegistrationBean<>(
                new ClientCertificateFilter(mtls, constraints, properties.allowedClients(), clock));
        registration.setName("clientCertificateFilter");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
        return registration;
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
