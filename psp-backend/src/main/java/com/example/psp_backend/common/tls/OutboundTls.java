package com.example.psp_backend.common.tls;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.stereotype.Component;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.stream.Stream;

/**
 * TLS za odlazne pozive PSP-a (plugin-i, webhook prodavcima). Veruje javnim CA-ovima (JDK) i,
 * kad je podešen {@code psp.tls.bundle}, i internom CA-u iz truststore-a tog SSL bundle-a, pa
 * radi i za naše servise (card-plugin, qr-plugin, parking) i za prodavce sa javnim sertifikatom.
 * Bez {@code psp.tls.bundle} (testovi) koristi se podrazumevani JDK kontekst.
 */
@Component
public class OutboundTls {

    private final SSLContext context;

    public OutboundTls(SslBundles bundles, @Value("${psp.tls.bundle:}") String bundleName) {
        try {
            if (bundleName == null || bundleName.isBlank()) {
                this.context = SSLContext.getDefault();
                return;
            }
            X509TrustManager jdk = x509(trustManagers(null));
            X509TrustManager internal = x509(bundles.getBundle(bundleName).getManagers().getTrustManagers());
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, new TrustManager[]{new EitherTrustManager(jdk, internal)}, null);
            this.context = ctx;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("TLS kontekst za odlazne pozive nije moguće napraviti", e);
        }
    }

    public SSLContext context() {
        return context;
    }

    private static TrustManager[] trustManagers(KeyStore store) throws GeneralSecurityException {
        TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(store);
        return factory.getTrustManagers();
    }

    private static X509TrustManager x509(TrustManager[] managers) {
        return Arrays.stream(managers).filter(X509TrustManager.class::isInstance).map(X509TrustManager.class::cast)
                .findFirst().orElseThrow(() -> new IllegalStateException("Nema X509 trust manager-a"));
    }

    /** sertifikat je ispravan ako ga prihvata bilo koji od dva trust manager-a */
    private record EitherTrustManager(X509TrustManager first, X509TrustManager second) implements X509TrustManager {

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            try {
                first.checkServerTrusted(chain, authType);
            } catch (CertificateException e) {
                second.checkServerTrusted(chain, authType);
            }
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            throw new CertificateException("Samo za odlazne pozive");
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return Stream.concat(Arrays.stream(first.getAcceptedIssuers()), Arrays.stream(second.getAcceptedIssuers()))
                    .toArray(X509Certificate[]::new);
        }
    }
}
