package com.example.card_plugin.config;

import com.example.card_plugin.security.InternalTokenFilter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * {@code /card/api/**} (PSP Core) traži {@code X-Internal-Token} (KT1; za KO mTLS i prema Core-u).
 * {@code /card/callbacks/bank} je dostupan samo na mTLS portu, sa sertifikatom banke
 * ({@link MtlsConfig}); plugin i tada ne veruje telu callback-a, nego status potvrđuje upitom
 * banci. {@code /card/return} otvara browser kupca.
 */
@Configuration
public class SecurityConfig {

    @Bean
    public FilterRegistrationBean<InternalTokenFilter> internalTokenFilter(InternalAuthProperties properties,
                                                                         Clock clock) {
        FilterRegistrationBean<InternalTokenFilter> registration =
                new FilterRegistrationBean<>(new InternalTokenFilter(properties.internalToken(), clock));
        registration.addUrlPatterns("/card/api/*");
        registration.setName("internalTokenFilter");
        return registration;
    }
}
