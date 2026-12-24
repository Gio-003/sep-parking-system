package com.example.acquirer_bank.security;

import javax.net.ssl.SSLEngine;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;
import java.net.Socket;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Arrays;

/**
 * TrustManager za odlazne TLS veze (callback ka card-plugin-u): posle uobičajene provere lanca
 * i imena hosta (delegat) primenjuje i nameConstraints CA-a ({@link CaNameConstraints}).
 * Proširuje {@link X509ExtendedTrustManager}, da bi delegat i dalje proveravao ime hosta.
 */
public final class ConstrainedTrustManager extends X509ExtendedTrustManager {

    private final X509ExtendedTrustManager delegate;
    private final CaNameConstraints constraints;

    private ConstrainedTrustManager(X509ExtendedTrustManager delegate, CaNameConstraints constraints) {
        this.delegate = delegate;
        this.constraints = constraints;
    }

    public static TrustManager[] wrap(TrustManager[] trustManagers, CaNameConstraints constraints) {
        return Arrays.stream(trustManagers)
                .map(tm -> {
                    if (!(tm instanceof X509ExtendedTrustManager x509)) {
                        throw new IllegalStateException("Nepodržan TrustManager: " + tm.getClass().getName());
                    }
                    return new ConstrainedTrustManager(x509, constraints);
                })
                .toArray(TrustManager[]::new);
    }

    @Override
    public void checkServerTrusted(X509Certificate[] chain, String authType, SSLEngine engine)
            throws CertificateException {
        delegate.checkServerTrusted(chain, authType, engine);
        constraints.check(chain[0]);
    }

    @Override
    public void checkServerTrusted(X509Certificate[] chain, String authType, Socket socket)
            throws CertificateException {
        delegate.checkServerTrusted(chain, authType, socket);
        constraints.check(chain[0]);
    }

    @Override
    public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
        delegate.checkServerTrusted(chain, authType);
        constraints.check(chain[0]);
    }

    @Override
    public void checkClientTrusted(X509Certificate[] chain, String authType, SSLEngine engine)
            throws CertificateException {
        delegate.checkClientTrusted(chain, authType, engine);
        constraints.check(chain[0]);
    }

    @Override
    public void checkClientTrusted(X509Certificate[] chain, String authType, Socket socket)
            throws CertificateException {
        delegate.checkClientTrusted(chain, authType, socket);
        constraints.check(chain[0]);
    }

    @Override
    public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
        delegate.checkClientTrusted(chain, authType);
        constraints.check(chain[0]);
    }

    @Override
    public X509Certificate[] getAcceptedIssuers() {
        return delegate.getAcceptedIssuers();
    }
}
