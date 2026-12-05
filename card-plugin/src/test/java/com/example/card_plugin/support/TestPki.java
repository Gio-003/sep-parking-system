package com.example.card_plugin.support;

import org.bouncycastle.asn1.DEROctetString;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.ExtendedKeyUsage;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.asn1.x509.GeneralSubtree;
import org.bouncycastle.asn1.x509.KeyPurposeId;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.asn1.x509.NameConstraints;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509ExtensionUtils;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;

/**
 * Sertifikati za mTLS testove, napravljeni u memoriji pri prvom korišćenju (u git-u nema ključeva).
 * Raspored je isti kao kod {@code scripts/mtls/generate-certs.sh}: interni CA sa nameConstraints
 * (localhost, acquirer-bank, card-plugin, 127.0.0.1) i sertifikati banke i plugina. Pored njih:
 * <ul>
 *     <li>{@link Pki#evil()}: CN=acquirer-bank, potpisan našim CA-om, ali za ime van ograničenja</li>
 *     <li>{@link Pki#foreign()}: CN=acquirer-bank i SAN localhost, ali od drugog CA-a</li>
 * </ul>
 * Fajlovi (PKCS12) su u privremenom direktorijumu, jer Spring SSL bundle i WireMock čitaju fajl.
 */
public final class TestPki {

    public static final String PASSWORD = "test-store-password";

    public static final Pki PKI = create();

    /** Ključ + sertifikat + CA, kao PKCS12 keystore. */
    public record Identity(String alias, X509Certificate certificate, KeyStore keyStore, Path file) {
    }

    public record Pki(X509Certificate ca, KeyStore trustStore, Path trustStoreFile,
                      Identity bank, Identity plugin, Identity evil, Identity evilServer,
                      Identity foreign) {
    }

    private TestPki() {
    }

    /** Klijentski TLS kontekst koji veruje našem CA-u; identity može biti null (bez sertifikata). */
    public static SSLContext clientContext(Identity identity) {
        try {
            KeyManagerFactory kmf = null;
            if (identity != null) {
                kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
                kmf.init(identity.keyStore(), PASSWORD.toCharArray());
            }
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(PKI.trustStore());
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(kmf == null ? null : kmf.getKeyManagers(), tmf.getTrustManagers(), new SecureRandom());
            return context;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static Pki create() {
        try {
            Path dir = Files.createTempDirectory("plugin-mtls-test");
            dir.toFile().deleteOnExit();

            KeyPair caKeys = ecKeyPair();
            X509Certificate ca = caCertificate("SEP Test CA", caKeys, true);
            KeyPair foreignCaKeys = ecKeyPair();
            X509Certificate foreignCa = caCertificate("Foreign Test CA", foreignCaKeys, false);

            KeyStore trustStore = KeyStore.getInstance("PKCS12");
            trustStore.load(null, null);
            trustStore.setCertificateEntry("sep-test-ca", ca);
            Path trustStoreFile = write(trustStore, dir.resolve("truststore.p12"));

            Identity bank = identity(dir, "acquirer-bank", ca, caKeys, true, "localhost", "acquirer-bank");
            Identity plugin = identity(dir, "card-plugin", ca, caKeys, true, "localhost", "card-plugin");
            Identity evil = identity(dir, "acquirer-bank", ca, caKeys, false, "evil.example.com");
            Identity evilServer = identity(dir, "acquirer-bank", ca, caKeys, true, "localhost", "evil.example.com");
            Identity foreign = identity(dir, "acquirer-bank", foreignCa, foreignCaKeys, true, "localhost");
            return new Pki(ca, trustStore, trustStoreFile, bank, plugin, evil, evilServer, foreign);
        } catch (Exception e) {
            throw new IllegalStateException("Test PKI nije napravljen", e);
        }
    }

    private static int counter = 0;

    private static Identity identity(Path dir, String cn, X509Certificate ca, KeyPair caKeys, boolean loopbackIp,
                                     String... dnsNames)
            throws Exception {
        KeyPair keys = ecKeyPair();
        GeneralName[] names = new GeneralName[dnsNames.length + (loopbackIp ? 1 : 0)];
        for (int i = 0; i < dnsNames.length; i++) {
            names[i] = new GeneralName(GeneralName.dNSName, dnsNames[i]);
        }
        if (loopbackIp) {
            names[dnsNames.length] = new GeneralName(GeneralName.iPAddress, "127.0.0.1");
        }
        Instant now = Instant.now();
        X509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                ca, serial(), Date.from(now.minus(Duration.ofMinutes(5))), Date.from(now.plus(Duration.ofDays(30))),
                new X500Name("CN=" + cn + ",O=SEP test"), keys.getPublic());
        JcaX509ExtensionUtils utils = new JcaX509ExtensionUtils();
        builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(false));
        builder.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.digitalSignature));
        builder.addExtension(Extension.extendedKeyUsage, false, new ExtendedKeyUsage(
                new KeyPurposeId[]{KeyPurposeId.id_kp_serverAuth, KeyPurposeId.id_kp_clientAuth}));
        builder.addExtension(Extension.subjectAlternativeName, false, new GeneralNames(names));
        builder.addExtension(Extension.authorityKeyIdentifier, false, utils.createAuthorityKeyIdentifier(ca));
        X509Certificate certificate = sign(builder, caKeys);

        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        keyStore.load(null, null);
        keyStore.setKeyEntry(cn, keys.getPrivate(), PASSWORD.toCharArray(), new Certificate[]{certificate, ca});
        Path file = write(keyStore, dir.resolve(cn + "-" + (++counter) + ".p12"));
        return new Identity(cn, certificate, keyStore, file);
    }

    private static X509Certificate caCertificate(String cn, KeyPair keys, boolean nameConstraints) throws Exception {
        Instant now = Instant.now();
        X500Name name = new X500Name("CN=" + cn + ",O=SEP test");
        X509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                name, serial(), Date.from(now.minus(Duration.ofMinutes(5))), Date.from(now.plus(Duration.ofDays(365))),
                name, keys.getPublic());
        builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(0));
        builder.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.keyCertSign | KeyUsage.cRLSign));
        builder.addExtension(Extension.subjectKeyIdentifier, false,
                new JcaX509ExtensionUtils().createSubjectKeyIdentifier(keys.getPublic()));
        if (nameConstraints) {
            GeneralSubtree[] permitted = {
                    new GeneralSubtree(new GeneralName(GeneralName.dNSName, "localhost")),
                    new GeneralSubtree(new GeneralName(GeneralName.dNSName, "acquirer-bank")),
                    new GeneralSubtree(new GeneralName(GeneralName.dNSName, "card-plugin")),
                    new GeneralSubtree(new GeneralName(GeneralName.iPAddress,
                            new DEROctetString(new byte[]{127, 0, 0, 1, (byte) 255, (byte) 255, (byte) 255, (byte) 255})))
            };
            builder.addExtension(Extension.nameConstraints, true, new NameConstraints(permitted, null));
        }
        return sign(builder, keys);
    }

    private static X509Certificate sign(X509v3CertificateBuilder builder, KeyPair issuerKeys) throws Exception {
        return new JcaX509CertificateConverter().getCertificate(
                builder.build(new JcaContentSignerBuilder("SHA256withECDSA").build(issuerKeys.getPrivate())));
    }

    private static KeyPair ecKeyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        return generator.generateKeyPair();
    }

    private static BigInteger serial() {
        return new BigInteger(64, new SecureRandom());
    }

    private static Path write(KeyStore keyStore, Path file) throws Exception {
        try (OutputStream out = Files.newOutputStream(file)) {
            keyStore.store(out, PASSWORD.toCharArray());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        file.toFile().deleteOnExit();
        return file;
    }
}
