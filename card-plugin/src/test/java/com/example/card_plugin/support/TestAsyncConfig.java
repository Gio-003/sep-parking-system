package com.example.card_plugin.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.core.task.TaskExecutor;

/** Javljanje Core-u se izvršava u niti koja ga pokreće, da testovi ne moraju da čekaju. */
@TestConfiguration
public class TestAsyncConfig {

    @Bean
    @Primary
    public TaskExecutor syncTaskExecutor() {
        return new SyncTaskExecutor();
    }
}
