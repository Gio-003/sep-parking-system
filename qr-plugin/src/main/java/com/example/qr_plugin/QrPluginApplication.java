package com.example.qr_plugin;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class QrPluginApplication {

    public static void main(String[] args) {
        SpringApplication.run(QrPluginApplication.class, args);
    }
}
