package com.example.acquirer_bank.service;

import com.example.acquirer_bank.config.BankProperties;
import com.example.acquirer_bank.config.NbsRateProperties;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Kurs u realnom vremenu: srednji kurs NBS ({@code exchange_middle}) sa javnog API-ja, keširan
 * {@code bank.exchange.nbs.cache-ttl}. Ako API ne odgovori ili vrati neispravan kurs, koristi se
 * tabela iz konfiguracije ({@link ConfigExchangeRateProvider}), pa plaćanje ne zavisi od
 * dostupnosti spoljnog servisa. Uključuje se sa {@code bank.exchange.nbs.enabled=true}.
 */
@Slf4j
@Service
@Primary
@ConditionalOnBooleanProperty(name = "bank.exchange.nbs.enabled")
public class NbsExchangeRateProvider implements ExchangeRateProvider {

    @JsonIgnoreProperties(ignoreUnknown = true)
    record NbsRate(String code, @JsonProperty("exchange_middle") BigDecimal middle, Integer parity) {
    }

    private record Cached(BigDecimal rate, Instant fetchedAt) {
    }

    private final String bankCurrency;
    private final ConfigExchangeRateProvider fallback;
    private final NbsRateProperties properties;
    private final RestClient rest;
    private final Clock clock;
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    public NbsExchangeRateProvider(BankProperties bank, ConfigExchangeRateProvider fallback,
                                   NbsRateProperties properties, Clock clock) {
        this.bankCurrency = bank.currency();
        this.fallback = fallback;
        this.properties = properties;
        this.clock = clock;
        HttpClient http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.timeout())
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(properties.timeout());
        this.rest = RestClient.builder().baseUrl(properties.apiUrl()).requestFactory(factory).build();
    }

    @Override
    public BigDecimal rateFor(String currency) {
        if (bankCurrency.equals(currency)) {
            return BigDecimal.ONE;
        }
        if (currency == null || !currency.matches("[A-Z]{3}")) {
            throw new UnsupportedCurrencyException(currency);
        }
        Instant now = clock.instant();
        Cached cached = cache.get(currency);
        if (cached != null && cached.fetchedAt().plus(properties.cacheTtl()).isAfter(now)) {
            return cached.rate();
        }
        try {
            NbsRate r = rest.get()
                    .uri("/currencies/{code}/rates/today", currency.toLowerCase(Locale.ROOT))
                    .retrieve()
                    .body(NbsRate.class);
            if (r == null || r.middle() == null || r.middle().signum() <= 0) {
                throw new IllegalStateException("odgovor bez srednjeg kursa");
            }
            int parity = r.parity() == null || r.parity() <= 0 ? 1 : r.parity();
            BigDecimal rate = r.middle().divide(BigDecimal.valueOf(parity), 6, RoundingMode.HALF_UP);
            cache.put(currency, new Cached(rate, now));
            log.info("Srednji kurs NBS za {}: {}", currency, rate);
            return rate;
        } catch (RestClientException | IllegalStateException e) {
            BigDecimal rate = fallback.rateFor(currency);
            log.warn("Kurs za {} sa NBS API-ja nije dostupan ({}); koristi se kurs iz konfiguracije {}",
                    currency, e.getMessage(), rate);
            return rate;
        }
    }
}
