package com.example.acquirer_bank.config;

import com.example.acquirer_bank.mobile.MobileAuthInterceptor;
import com.example.acquirer_bank.mobile.MobileTokens;
import org.springframework.context.annotation.Bean;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.time.Clock;
import java.time.Duration;

@Configuration
@EnableAsync
public class AppConfig implements WebMvcConfigurer {

    private final PaymentProperties paymentProperties;
    private final MobileProperties mobileProperties;
    private final MobileTokens mobileTokens;

    public AppConfig(PaymentProperties paymentProperties, MobileProperties mobileProperties,
                     @Lazy MobileTokens mobileTokens) {
        this.paymentProperties = paymentProperties;
        this.mobileProperties = mobileProperties;
        this.mobileTokens = mobileTokens;
    }

    /**
     * Sve provere vremena (istek forme, istek kartice) idu preko ovog sata, da bi testovi mogli
     * da ga pomeraju. Otkucava u mikrosekundama, koliko čuva Postgres: inače bi vreme u odgovoru
     * ili callback-u (nanosekunde) odstupalo od istog vremena pročitanog iz baze kasnije.
     */
    @Bean
    public Clock clock() {
        return Clock.tick(Clock.systemDefaultZone(), Duration.ofNanos(1_000));
    }

    /**
     * Forma (browser) zove /bank/pay/** i /bank/qr/**, mobilna aplikacija /bank/mobile/**;
     * /bank/api/** zovu plugin-i server-server, bez CORS-a.
     */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        if (!paymentProperties.formOrigins().isEmpty()) {
            String[] origins = paymentProperties.formOrigins().toArray(String[]::new);
            registry.addMapping("/bank/pay/**").allowedOrigins(origins)
                    .allowedMethods("GET", "POST").allowedHeaders("Content-Type");
            registry.addMapping("/bank/qr/**").allowedOrigins(origins).allowedMethods("GET");
        }
        if (!mobileProperties.origins().isEmpty()) {
            registry.addMapping("/bank/mobile/**")
                    .allowedOrigins(mobileProperties.origins().toArray(String[]::new))
                    .allowedMethods("GET", "POST")
                    .allowedHeaders("Content-Type", "Authorization");
        }
    }

    /** Lozinke klijenata mobilne aplikacije. */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /** JWT klijenta za /bank/mobile/** (osim prijave). */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new MobileAuthInterceptor(mobileTokens, clock()))
                .addPathPatterns("/bank/mobile/**")
                .excludePathPatterns("/bank/mobile/login");
    }
}
