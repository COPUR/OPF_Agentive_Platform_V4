package com.xbank.opf.cognitive;

import com.xbank.opf.cognitive.infrastructure.config.CognitiveModuleProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(CognitiveModuleProperties.class)
public class CognitiveApplication {
    public static void main(String[] args) {
        SpringApplication.run(CognitiveApplication.class, args);
    }
}
