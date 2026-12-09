package com.example.acquirer_bank.mobile;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Optional;

/**
 * {@code /bank/mobile/**} osim prijave traži {@code Authorization: Bearer <jwt>} klijenta banke;
 * ID klijenta ide u atribut zahteva {@link #USER_ATTRIBUTE}, a bez ispravnog tokena odgovor je 401.
 * Interceptor (a ne servlet filter), da i odgovor 401 nosi CORS zaglavlja, pa aplikacija vidi
 * da je prijava istekla, a ne grešku mreže.
 */
public class MobileAuthInterceptor implements HandlerInterceptor {

    public static final String USER_ATTRIBUTE = "bank.mobile.user";
    private static final String BEARER = "Bearer ";

    private final MobileTokens tokens;
    private final Clock clock;

    public MobileAuthInterceptor(MobileTokens tokens, Clock clock) {
        this.tokens = tokens;
        this.clock = clock;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        Optional<Long> user = header != null && header.startsWith(BEARER)
                ? tokens.verify(header.substring(BEARER.length()).trim()) : Optional.empty();
        if (user.isPresent()) {
            request.setAttribute(USER_ATTRIBUTE, user.get());
            return true;
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"timestamp\":\"" + clock.instant()
                + "\",\"status\":401,\"error\":\"Unauthorized\",\"message\":\"Potrebna je prijava\",\"fieldErrors\":[]}");
        return false;
    }
}
