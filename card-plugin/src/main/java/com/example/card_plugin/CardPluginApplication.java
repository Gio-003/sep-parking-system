package com.example.card_plugin;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class CardPluginApplication {

    public static void main(String[] args) {
        SpringApplication.run(CardPluginApplication.class, args);
    }
}
