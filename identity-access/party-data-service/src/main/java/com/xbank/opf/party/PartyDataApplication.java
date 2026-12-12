package com.xbank.opf.party;

import com.xbank.opf.party.infrastructure.config.PartyModuleProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(PartyModuleProperties.class)
public class PartyDataApplication {
    public static void main(String[] args) {
        SpringApplication.run(PartyDataApplication.class, args);
    }
}
