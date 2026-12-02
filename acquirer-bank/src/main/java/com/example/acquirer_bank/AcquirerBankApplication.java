package com.example.acquirer_bank;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class AcquirerBankApplication {

    public static void main(String[] args) {
        SpringApplication.run(AcquirerBankApplication.class, args);
    }
}
