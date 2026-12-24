package com.example.acquirer_bank.security;

import org.bouncycastle.asn1.ASN1OctetString;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralSubtree;
import org.bouncycastle.asn1.x509.NameConstraintValidatorException;
import org.bouncycastle.asn1.x509.NameConstraints;
import org.bouncycastle.asn1.x509.PKIXNameConstraintValidator;

import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateException;
import java.security.cert.CertificateParsingException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * Primenjuje {@code nameConstraints} CA sertifikata iz truststore-a na sertifikat druge strane.
 * <p>
 * JDK (PKIX) ograničenja iz trust anchor-a, tj. root CA-a, <b>ne primenjuje</b>: sertifikat za
 * {@code evil.example.com} potpisan našim CA-om prošao bi proveru lanca. Browseri i Windows ih
 * primenjuju, pa ova klasa daje isto ponašanje i u Javi. Provera imena je iz BouncyCastle-a
 * ({@link PKIXNameConstraintValidator}, RFC 5280), da se ne piše sopstveni ASN.1 parser.
 * <p>
 * Strože od RFC 5280: sertifikat mora imati subjectAltName i sme da sadrži samo DNS, IP,
 * e-mail i URI imena.
 */
public final class CaNameConstraints {

    private record Anchor(X509Certificate ca, NameConstraints constraints) {
    }

    private final List<Anchor> anchors;

    private CaNameConstraints(List<Anchor> anchors) {
        this.anchors = List.copyOf(anchors);
    }

    /** Uzima sve CA sertifikate (trusted entries) iz truststore-a. */
    public static CaNameConstraints fromTrustStore(KeyStore trustStore) {
        if (trustStore == null) {
            throw new IllegalStateException("SSL bundle nema truststore");
        }
        List<Anchor> anchors = new ArrayList<>();
        try {
            for (String alias : Collections.list(trustStore.aliases())) {
                if (trustStore.isCertificateEntry(alias)
                        && trustStore.getCertificate(alias) instanceof X509Certificate ca) {
                    anchors.add(new Anchor(ca, constraintsOf(ca)));
                }
            }
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Truststore nije moguće pročitati", e);
        }
        if (anchors.isEmpty()) {
            throw new IllegalStateException("Truststore ne sadrži nijedan CA sertifikat");
        }
        return new CaNameConstraints(anchors);
    }

    /**
     * @param leaf sertifikat druge strane, čiji je lanac već proveren
     * @throws CertificateException ako sertifikat nije direktno izdat CA-om iz truststore-a ili
     *                              ako neko ime u njemu nije u ograničenjima tog CA-a
     */
    public void check(X509Certificate leaf) throws CertificateException {
        Anchor anchor = anchors.stream()
                .filter(a -> issuedBy(leaf, a.ca()))
                .findFirst()
                .orElseThrow(() -> new CertificateException("Sertifikat nije izdat CA-om iz truststore-a"));
        if (anchor.constraints() == null) {
            return;
        }
        PKIXNameConstraintValidator validator = validatorFor(anchor.constraints());
        try {
            X500Name subject = X500Name.getInstance(leaf.getSubjectX500Principal().getEncoded());
            validator.checkPermittedDN(subject);
            validator.checkExcludedDN(subject);
            for (GeneralName name : subjectAltNames(leaf)) {
                validator.checkPermitted(name);
                validator.checkExcluded(name);
            }
        } catch (NameConstraintValidatorException e) {
            throw new CertificateException("Ime u sertifikatu je van ograničenja CA-a: " + e.getMessage());
        }
    }

    private static NameConstraints constraintsOf(X509Certificate ca) {
        byte[] extension = ca.getExtensionValue(Extension.nameConstraints.getId());
        if (extension == null) {
            return null;
        }
        return NameConstraints.getInstance(ASN1OctetString.getInstance(extension).getOctets());
    }

    /** Nov validator po proveri: PKIXNameConstraintValidator nije napravljen za deljenje među nitima. */
    private static PKIXNameConstraintValidator validatorFor(NameConstraints constraints) {
        PKIXNameConstraintValidator validator = new PKIXNameConstraintValidator();
        if (constraints.getPermittedSubtrees() != null) {
            validator.intersectPermittedSubtree(constraints.getPermittedSubtrees());
        }
        if (constraints.getExcludedSubtrees() != null) {
            for (GeneralSubtree subtree : constraints.getExcludedSubtrees()) {
                validator.addExcludedSubtree(subtree);
            }
        }
        return validator;
    }

    private static List<GeneralName> subjectAltNames(X509Certificate leaf) throws CertificateException {
        Collection<List<?>> entries;
        try {
            entries = leaf.getSubjectAlternativeNames();
        } catch (CertificateParsingException e) {
            throw new CertificateException("subjectAltName nije moguće pročitati", e);
        }
        if (entries == null || entries.isEmpty()) {
            throw new CertificateException("Sertifikat nema subjectAltName");
        }
        List<GeneralName> names = new ArrayList<>();
        for (List<?> entry : entries) {
            int type = (Integer) entry.get(0);
            if (type != GeneralName.dNSName && type != GeneralName.iPAddress
                    && type != GeneralName.rfc822Name && type != GeneralName.uniformResourceIdentifier) {
                throw new CertificateException("Nepodržan tip imena u subjectAltName: " + type);
            }
            names.add(new GeneralName(type, (String) entry.get(1)));
        }
        return names;
    }

    private static boolean issuedBy(X509Certificate leaf, X509Certificate ca) {
        if (!leaf.getIssuerX500Principal().equals(ca.getSubjectX500Principal())) {
            return false;
        }
        try {
            leaf.verify(ca.getPublicKey());
            return true;
        } catch (GeneralSecurityException e) {
            return false;
        }
    }
}
