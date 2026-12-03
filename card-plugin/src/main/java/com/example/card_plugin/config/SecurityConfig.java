package com.example.card_plugin.config;

import com.example.card_plugin.security.InternalTokenFilter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * Autentifikacija za KT1: samo {@code /card/api/**} (PSP Core) traži {@code X-Internal-Token}.
 * {@code /card/callbacks/bank} je otvoren, ali plugin ne veruje telu callback-a nego status
 * uvek potvrđuje upitom banci. {@code /card/return} otvara browser kupca.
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
