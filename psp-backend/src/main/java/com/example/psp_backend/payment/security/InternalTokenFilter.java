package com.example.psp_backend.payment.security;

import com.example.psp_backend.payment.plugin.PspPluginProperties;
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
import java.util.Map;

/**
 * Autentifikacija plugin-a na /api/internal/**: zaglavlje {@code X-Internal-Token}, poređeno u
 * konstantnom vremenu sa {@code psp.plugins.<kod>.token}. Uspešan poziv dobija
 * {@link PluginPrincipal} sa kodom metode, da bi kontroler proverio da plugin menja samo
 * transakcije svoje metode. Za KT1; za KO prelazi na mTLS.
 * <p>
 * Nije Spring bean (pravi ga PaymentSecurityConfig).
 */
public class InternalTokenFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Internal-Token";
    public static final String ROLE = "ROLE_PLUGIN";

    private static final Logger log = LoggerFactory.getLogger(InternalTokenFilter.class);

    private final Map<String, PspPluginProperties.Plugin> plugins;

    public InternalTokenFilter(PspPluginProperties properties) {
        this.plugins = properties.plugins();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !PaymentPaths.isInternalApi(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String token = request.getHeader(HEADER);
        if (token != null) {
            String methodCode = match(token);
            if (methodCode != null) {
                SecurityContext context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                        new PluginPrincipal(methodCode), null, AuthorityUtils.createAuthorityList(ROLE)));
                SecurityContextHolder.setContext(context);
            } else {
                log.warn("Neispravan interni token ({} {})", request.getMethod(), request.getRequestURI());
            }
        }
        chain.doFilter(request, response);
    }

    /** prolazi kroz sve plugin-e bez ranog izlaska, da vreme ne otkriva koji token je blizu */
    private String match(String token) {
        String matched = null;
        for (Map.Entry<String, PspPluginProperties.Plugin> e : plugins.entrySet()) {
            if (e.getValue().hasToken() && Secrets.equal(token, e.getValue().token()) && matched == null) {
                matched = e.getKey();
            }
        }
        return matched;
    }
}
