package com.example.card_plugin.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ThreadPoolExecutor;

@Configuration
public class AppConfig {

    /**
     * Sve provere vremena (pspTimestamp, istek forme, reconciler) idu preko ovog sata, da bi
     * testovi mogli da ga pomeraju. Otkucava u mikrosekundama, koliko čuva Postgres i koliko
     * banka koristi za pspTimestamp: inače se vreme poslato banci i vreme pročitano iz baze
     * ne bi poklapali pri uparivanju callback-a.
     */
    @Bean
    public Clock clock() {
        return Clock.tick(Clock.systemUTC(), Duration.ofNanos(1_000));
    }

    /**
     * Pozadinsko javljanje statusa Core-u (sa pauzama između pokušaja). Ograničen red: ako se
     * napuni, zadatak se odbacuje, a status kasnije šalje reconciler (coreNotifiedAt je i dalje null).
     */
    @Bean
    public ThreadPoolTaskExecutor coreNotifyExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("core-notify-");
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(500);
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.DiscardPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        return executor;
    }
}
