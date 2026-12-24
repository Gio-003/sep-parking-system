package com.example.acquirer_bank.security;

import org.junit.jupiter.api.Test;

import java.security.KeyStore;
import java.security.cert.CertificateException;

import static com.example.acquirer_bank.support.TestPki.PKI;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CaNameConstraintsTest {

    private final CaNameConstraints constraints = CaNameConstraints.fromTrustStore(PKI.trustStore());

    @Test
    void certificatesForPermittedNamesPass() {
        assertThatCode(() -> constraints.check(PKI.plugin().certificate())).doesNotThrowAnyException();
        assertThatCode(() -> constraints.check(PKI.bank().certificate())).doesNotThrowAnyException();
    }

    @Test
    void certificateForOtherNameSignedByOurCaIsRejected() {
        assertThatThrownBy(() -> constraints.check(PKI.evil().certificate()))
                .isInstanceOf(CertificateException.class)
                .hasMessageContaining("van ograničenja");
    }

    @Test
    void oneNameOutsideConstraintsIsEnoughToReject() {
        // SAN ima i localhost (dozvoljen) i evil.example.com (nije)
        assertThatThrownBy(() -> constraints.check(PKI.evilServer().certificate()))
                .isInstanceOf(CertificateException.class);
    }

    @Test
    void certificateFromOtherCaIsRejected() {
        assertThatThrownBy(() -> constraints.check(PKI.foreign().certificate()))
                .isInstanceOf(CertificateException.class)
                .hasMessageContaining("nije izdat");
    }

    @Test
    void trustStoreWithoutCaIsRefused() throws Exception {
        KeyStore empty = KeyStore.getInstance("PKCS12");
        empty.load(null, null);
        assertThatThrownBy(() -> CaNameConstraints.fromTrustStore(empty))
                .isInstanceOf(IllegalStateException.class);
    }
}
