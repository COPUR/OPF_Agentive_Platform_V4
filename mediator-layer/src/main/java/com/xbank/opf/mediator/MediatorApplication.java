package com.xbank.opf.mediator;

import com.xbank.opf.mediator.infrastructure.config.MediatorModuleProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(MediatorModuleProperties.class)
public class MediatorApplication {
    public static void main(String[] args) {
        SpringApplication.run(MediatorApplication.class, args);
    }
}
