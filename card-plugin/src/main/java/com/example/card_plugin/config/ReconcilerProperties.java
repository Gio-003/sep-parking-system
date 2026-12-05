package com.example.card_plugin.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Reconciler: pita banku za plaćanja bez ishoda i ponovo šalje Core-u neisporučene statuse.
 *
 * @param enabled          da li se pokreće po rasporedu (u testovima isključen, test ga zove ručno)
 * @param interval         pauza između dva prolaza
 * @param pendingGrace     koliko posle isteka forme se čeka pre upita banci (banka: processing-timeout 2m)
 * @param initiatedTimeout koliko posle init-a bez odgovora banke se pita banka (TTL forme 15m + 2m)
 * @param notifyGrace      koliko se čeka pozadinsko javljanje pre nego što ga reconciler ponovi
 * @param batchSize        najviše redova po vrsti u jednom prolazu
 */
@ConfigurationProperties(prefix = "card.reconciler")
public record ReconcilerProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("30s") Duration interval,
        @DefaultValue("2m") Duration pendingGrace,
        @DefaultValue("17m") Duration initiatedTimeout,
        @DefaultValue("1m") Duration notifyGrace,
        @DefaultValue("100") int batchSize) {
}
