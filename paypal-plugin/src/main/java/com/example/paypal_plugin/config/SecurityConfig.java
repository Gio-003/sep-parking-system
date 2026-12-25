package com.example.paypal_plugin.config;

import com.example.paypal_plugin.security.InternalTokenFilter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * {@code /paypal/api/**} (PSP Core) traži {@code X-Internal-Token} (KT1; za KO mTLS i prema Core-u).
 * {@code /paypal/return} otvara browser kupca.
 */
@Configuration
public class SecurityConfig {

    @Bean
    public FilterRegistrationBean<InternalTokenFilter> internalTokenFilter(InternalAuthProperties properties,
                                                                         Clock clock) {
        FilterRegistrationBean<InternalTokenFilter> registration =
                new FilterRegistrationBean<>(new InternalTokenFilter(properties.internalToken(), clock));
        registration.addUrlPatterns("/paypal/api/*");
        registration.setName("internalTokenFilter");
        return registration;
    }
}
