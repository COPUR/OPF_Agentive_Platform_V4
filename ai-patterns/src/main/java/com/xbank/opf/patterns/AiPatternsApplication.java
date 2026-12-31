package com.xbank.opf.patterns;

import com.xbank.opf.patterns.fte.config.AiPatternsModuleProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * Spring Boot 4.2 executable entrypoint for the ai-patterns microservice container.
 */
@SpringBootApplication
@EnableConfigurationProperties(AiPatternsModuleProperties.class)
public class AiPatternsApplication {

    public static void main(String[] args) {
        SpringApplication.run(AiPatternsApplication.class, args);
    }
}
