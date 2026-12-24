package com.example.psp_backend.payment.security;

import com.example.psp_backend.common.util.ApiKeyGenerator;
import com.example.psp_backend.model.Client;
import com.example.psp_backend.repository.ClientRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Autentifikacija prodavca na /api/v1/**: zaglavlja {@code X-Merchant-Id} i {@code X-Api-Key}.
 * <p>
 * API ključ se poredi kao SHA-256 heš sa {@code Client.apiKeyHash}, u konstantnom vremenu.
 * Nepoznat ili neaktivan prodavac, pogrešan ključ i izostavljeno zaglavlje izgledaju isto:
 * filter ne postavlja autentifikaciju, pa lanac vraća 401 "Neispravni pristupni podaci".
 * Ključ se nikad ne loguje.
 * <p>
 * Nije Spring bean (pravi ga PaymentSecurityConfig), da ga Boot ne bi registrovao kao
 * globalni servlet filter.
 */
public class ApiKeyAuthenticationFilter extends OncePerRequestFilter {

    public static final String MERCHANT_ID_HEADER = "X-Merchant-Id";
    public static final String API_KEY_HEADER = "X-Api-Key";
    public static final String ROLE = "ROLE_MERCHANT";

    private static final Logger log = LoggerFactory.getLogger(ApiKeyAuthenticationFilter.class);
    private static final int MAX_HEADER_LENGTH = 256;
    /** heš sa kojim se poredi kad prodavac ne postoji, da vreme odgovora ne otkriva da li postoji */
    private static final byte[] DUMMY_HASH = ApiKeyGenerator.sha256("nepostojeci-prodavac")
            .getBytes(StandardCharsets.US_ASCII);

    private final ClientRepository clients;

    public ApiKeyAuthenticationFilter(ClientRepository clients) {
        this.clients = clients;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !PaymentPaths.isMerchantApi(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String merchantId = request.getHeader(MERCHANT_ID_HEADER);
        String apiKey = request.getHeader(API_KEY_HEADER);
        if (merchantId != null && apiKey != null) {
            Client client = authenticate(merchantId, apiKey);
            if (client != null) {
                SecurityContext context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                        new MerchantPrincipal(client.getId(), client.getMerchantId()), null,
                        AuthorityUtils.createAuthorityList(ROLE)));
                SecurityContextHolder.setContext(context);
            } else {
                log.warn("Neuspela autentifikacija prodavca (merchantId={}, {} {})",
                        safe(merchantId), request.getMethod(), request.getRequestURI());
            }
        }
        chain.doFilter(request, response);
    }

    private Client authenticate(String merchantId, String apiKey) {
        if (merchantId.length() > MAX_HEADER_LENGTH || apiKey.length() > MAX_HEADER_LENGTH) {
            return null;
        }
        Client client = clients.findByMerchantId(merchantId);
        byte[] expected = client != null
                ? client.getApiKeyHash().getBytes(StandardCharsets.US_ASCII)
                : DUMMY_HASH;
        byte[] actual = ApiKeyGenerator.sha256(apiKey).getBytes(StandardCharsets.US_ASCII);
        boolean keyMatches = MessageDigest.isEqual(expected, actual);
        return client != null && keyMatches && client.isActive() ? client : null;
    }

    /** merchantId iz zaglavlja ide u log samo očišćen (bez novih redova i dugačkih vrednosti) */
    private static String safe(String value) {
        String cleaned = value.replaceAll("[^A-Za-z0-9._-]", "?");
        return cleaned.length() > 64 ? cleaned.substring(0, 64) + "…" : cleaned;
    }
}
