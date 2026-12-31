package com.xbank.opf.patterns;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.SpringBootApplication;

class AiPatternsApplicationTest {

    @Test
    void declaresSpringBootApplicationEntrypointForContainerBoot() throws NoSuchMethodException {
        assertNotNull(AiPatternsApplication.class.getAnnotation(SpringBootApplication.class));
        assertNotNull(AiPatternsApplication.class.getMethod("main", String[].class));
    }
}
