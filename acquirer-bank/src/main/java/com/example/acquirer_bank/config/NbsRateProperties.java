package com.example.acquirer_bank.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Kurs u realnom vremenu: srednji kurs NBS sa javnog API-ja. Ako API nije dostupan, koristi se
 * tabela iz konfiguracije ({@code bank.exchange.rates.*}).
 *
 * @param enabled  da li se kurs čita sa API-ja (u testovima isključeno)
 * @param apiUrl   osnova API-ja; kurs se čita sa {@code {apiUrl}/currencies/{valuta}/rates/today}
 * @param cacheTtl koliko dugo važi pročitan kurs (NBS menja kurs jednom dnevno)
 * @param timeout  timeout za konekciju i odgovor
 */
@ConfigurationProperties(prefix = "bank.exchange.nbs")
public record NbsRateProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("https://kurs.resenje.org/api/v1") String apiUrl,
        @DefaultValue("1h") Duration cacheTtl,
        @DefaultValue("3s") Duration timeout) {
}
