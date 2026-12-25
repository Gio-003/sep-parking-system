package com.example.parking_backend.session;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * Parcijalni unique indeks: najviše jedno PENDING produženje po sesiji. Hibernate unique
 * constraint ovo ne ume (važi samo za jedan status). H2 u testovima nema parcijalne indekse,
 * pa se indeks pravi samo na PostgreSQL-u, posle Hibernate šeme.
 */
@Component
public class PendingExtensionIndex implements ApplicationRunner {

    static final String INDEX_NAME = "ux_one_pending_ext";

    private static final Logger log = LoggerFactory.getLogger(PendingExtensionIndex.class);

    private final JdbcTemplate jdbc;
    private final DataSource dataSource;

    public PendingExtensionIndex(JdbcTemplate jdbc, DataSource dataSource) {
        this.jdbc = jdbc;
        this.dataSource = dataSource;
    }

    @Override
    public void run(ApplicationArguments args) throws SQLException {
        if (!postgresql()) {
            return;
        }
        jdbc.execute("""
                CREATE UNIQUE INDEX IF NOT EXISTS ux_one_pending_ext
                    ON session_extension (session_id)
                    WHERE status = 'PENDING'
                """);
        log.info("Indeks {} je spreman", INDEX_NAME);
    }

    private boolean postgresql() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            String product = connection.getMetaData().getDatabaseProductName();
            return product != null && product.toLowerCase().contains("postgresql");
        }
    }
}
