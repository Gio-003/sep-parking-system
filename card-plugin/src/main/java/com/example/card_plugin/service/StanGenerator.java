package com.example.card_plugin.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * STAN iz DB sekvence {@code card_stan_seq} (schema.sql): 6 cifara sa vodećim nulama,
 * posle 999999 kreće od 000001. Sekvenca je zajednička za sve instance plugina, pa dve
 * instance nikad ne dobiju isti STAN u istom krugu.
 */
@Component
public class StanGenerator {

    private final JdbcTemplate jdbcTemplate;

    public StanGenerator(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public String next() {
        Long value = jdbcTemplate.queryForObject("SELECT nextval('card_stan_seq')", Long.class);
        if (value == null) {
            throw new IllegalStateException("Sekvenca card_stan_seq nije vratila vrednost");
        }
        return String.format("%06d", value);
    }
}
