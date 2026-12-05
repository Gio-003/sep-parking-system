package com.example.card_plugin.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.naming.InvalidNameException;
import javax.naming.ldap.LdapName;
import javax.naming.ldap.Rdn;
import javax.security.auth.x500.X500Principal;
import java.io.IOException;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.util.List;
import java.util.Set;

/**
 * Autorizacija na mTLS portu. Tomcat je već proverio lanac do internog CA-a (bez važećeg
 * sertifikata handshake ne uspeva); ovaj filter za <b>svaki</b> zahtev na mTLS portu dodatno traži:
 * <ol>
 *     <li>da su imena u sertifikatu u nameConstraints CA-a ({@link CaNameConstraints}), jer ih
 *     JDK za root CA ne proverava;</li>
 *     <li>da je CN na listi dozvoljenih klijenata: isti CA potpisuje i sertifikat samog plugina.</li>
 * </ol>
 * Odbijeni zahtev dobija 403 bez razloga; razlog i subject sertifikata idu u log (PCI DSS 10).
 */
@Slf4j
public class ClientCertificateFilter extends OncePerRequestFilter {

    /** Atribut zahteva sa CN-om proverenog klijenta. */
    public static final String CLIENT_ATTRIBUTE = "card.mtls.client";
    private static final String CERTIFICATES_ATTRIBUTE = "jakarta.servlet.request.X509Certificate";

    private final MtlsConnector mtlsConnector;
    private final CaNameConstraints constraints;
    private final Set<String> allowedClients;
    private final Clock clock;

    public ClientCertificateFilter(MtlsConnector mtlsConnector, CaNameConstraints constraints,
                                   List<String> allowedClients, Clock clock) {
        this.mtlsConnector = mtlsConnector;
        this.constraints = constraints;
        this.allowedClients = Set.copyOf(allowedClients);
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        if (!mtlsConnector.isMtlsPort(request.getLocalPort())) {
            chain.doFilter(request, response);
            return;
        }
        X509Certificate[] certificates = (X509Certificate[]) request.getAttribute(CERTIFICATES_ATTRIBUTE);
        if (certificates == null || certificates.length == 0) {
            reject(request, response, null, "nema klijentskog sertifikata");
            return;
        }
        X509Certificate leaf = certificates[0];
        try {
            constraints.check(leaf);
        } catch (CertificateException e) {
            reject(request, response, leaf, e.getMessage());
            return;
        }
        String client = commonName(leaf.getSubjectX500Principal());
        if (client == null || !allowedClients.contains(client)) {
            reject(request, response, leaf, "CN nije među dozvoljenim klijentima");
            return;
        }
        request.setAttribute(CLIENT_ATTRIBUTE, client);
        log.debug("mTLS klijent {}: {} {}", client, request.getMethod(), request.getRequestURI());
        chain.doFilter(request, response);
    }

    private void reject(HttpServletRequest request, HttpServletResponse response, X509Certificate leaf,
                        String reason) throws IOException {
        log.warn("Odbijen mTLS zahtev {} {} sa {}: {} (subject: {})", request.getMethod(), request.getRequestURI(),
                request.getRemoteAddr(), reason, leaf == null ? "-" : leaf.getSubjectX500Principal().getName());
        SecurityErrors.write(response, HttpServletResponse.SC_FORBIDDEN, "Forbidden",
                "Klijentski sertifikat nije dozvoljen", clock);
    }

    /** CN iz subject-a; null ako ga nema ili ih ima više (dvosmisleno). */
    static String commonName(X500Principal subject) {
        try {
            List<String> names = new LdapName(subject.getName(X500Principal.RFC2253)).getRdns().stream()
                    .filter(rdn -> rdn.getType().equalsIgnoreCase("CN"))
                    .map(Rdn::getValue)
                    .map(String::valueOf)
                    .toList();
            return names.size() == 1 ? names.get(0) : null;
        } catch (InvalidNameException e) {
            return null;
        }
    }
}
