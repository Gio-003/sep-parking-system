package com.example.card_plugin.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;

/**
 * Deli putanje po portovima: {@code /card/callbacks/**} (callback banke) je dostupan <b>samo</b> na
 * mTLS portu, a na mTLS portu je dostupan samo on. Bez ovoga bi callback mogao da se pošalje na
 * glavnom portu (8083), bez klijentskog sertifikata, i mTLS bi bio zaobiđen.
 * <p>
 * Putanja se proverava i u sirovom obliku (URI iz zahteva) i u normalizovanom (servlet path),
 * da {@code /card/return/../callbacks/bank} ili slični oblici ne bi prošli pored provere.
 * Pogrešan port dobija 404, kao da putanja ne postoji.
 */
@Slf4j
public class PortRoutingFilter extends OncePerRequestFilter {

    static final String MTLS_PREFIX = "/card/callbacks";

    private final MtlsConnector mtlsConnector;
    private final Clock clock;

    public PortRoutingFilter(MtlsConnector mtlsConnector, Clock clock) {
        this.mtlsConnector = mtlsConnector;
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        boolean onMtlsPort = mtlsConnector.isMtlsPort(request.getLocalPort());
        boolean mtlsPath = isUnder(request.getRequestURI()) || isUnder(normalizedPath(request));
        if (onMtlsPort != mtlsPath) {
            log.warn("Odbijen {} {} na portu {} (putanja nije za ovaj port) sa {}", request.getMethod(),
                    request.getRequestURI(), request.getLocalPort(), request.getRemoteAddr());
            SecurityErrors.write(response, HttpServletResponse.SC_NOT_FOUND, "Not Found", "Ne postoji", clock);
            return;
        }
        chain.doFilter(request, response);
    }

    private static String normalizedPath(HttpServletRequest request) {
        String pathInfo = request.getPathInfo();
        return request.getServletPath() + (pathInfo == null ? "" : pathInfo);
    }

    private static boolean isUnder(String path) {
        return path != null && (path.equals(MTLS_PREFIX) || path.startsWith(MTLS_PREFIX + "/"));
    }
}
