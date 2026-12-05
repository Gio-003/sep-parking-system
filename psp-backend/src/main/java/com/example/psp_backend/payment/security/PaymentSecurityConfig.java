package com.example.psp_backend.payment.security;

import com.example.psp_backend.payment.plugin.PspPluginProperties;
import com.example.psp_backend.repository.ClientRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;

import java.time.Clock;

/**
 * Zaseban filter lanac za plaćanja, ispred postojećeg WebSecurityConfig-a ({@code @Order(1)}),
 * koji ostaje nepromenjen za sve ostale putanje.
 * <ul>
 *   <li>{@code /api/v1/**}: prodavac (parking), API ključ → ROLE_MERCHANT</li>
 *   <li>{@code /api/internal/**}: plugin-i, {@code X-Internal-Token} → ROLE_PLUGIN</li>
 *   <li>{@code /checkout/**}: browser kupca, javno (UUID transakcije u putanji je nepogodiv)</li>
 * </ul>
 * Sve ostalo u ovim prefiksima je zabranjeno. Bez sesija, CSRF-a i JWT filtera dashboard-a.
 */
@Configuration
public class PaymentSecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(PaymentSecurityConfig.class);

    @Bean
    @Order(1)
    SecurityFilterChain paymentFilterChain(HttpSecurity http, ClientRepository clients,
                                           PspPluginProperties plugins, Clock clock) throws Exception {
        plugins.plugins().forEach((code, plugin) -> {
            if (!plugin.hasToken()) {
                log.warn("psp.plugins.{}.token nije podešen: plugin {} ne može da zove /api/internal/**",
                        code.toLowerCase(), code);
            }
        });
        SecurityErrors errors = new SecurityErrors(clock);

        http.securityMatcher("/api/v1/**", "/api/internal/**", "/checkout/**")
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/v1/**").hasAuthority(ApiKeyAuthenticationFilter.ROLE)
                        .requestMatchers("/api/internal/**").hasAuthority(InternalTokenFilter.ROLE)
                        .requestMatchers("/checkout/**").permitAll()
                        .anyRequest().denyAll())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(errors::unauthorized)
                        .accessDeniedHandler(errors::forbidden))
                .addFilterBefore(new ApiKeyAuthenticationFilter(clients), AnonymousAuthenticationFilter.class)
                .addFilterBefore(new InternalTokenFilter(plugins), AnonymousAuthenticationFilter.class);
        return http.build();
    }
}
