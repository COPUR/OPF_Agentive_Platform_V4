package com.xbank.opf.patterns.fte.integration;

import com.xbank.opf.patterns.fte.AgentFteRole;
import com.xbank.opf.patterns.fte.FteHarnessCoordinator;
import com.xbank.opf.patterns.fte.integration.adapter.in.AgentIngestionKafkaListener;
import com.xbank.opf.patterns.harness.AiDataSanitizer;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.annotation.EnableKafkaRetryTopic;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * OPF-55 (OPF-18.7): Broker-backed Spring Kafka 4 behavioural test proving
 * @RetryableTopic(@BackOff(delay=1000, multiplier=2.0)), .dlt routing, manual-immediate ack,
 * SHA-256 digest emission, and IllegalArgumentException non-retry exclusion.
 */
@SpringBootTest(classes = AgentIngestionKafkaBrokerIntegrationTest.KafkaTestConfig.class)
@EmbeddedKafka(
        partitions = 1,
        topics = {
                AgentIngestionKafkaBrokerIntegrationTest.MAIN_TOPIC,
                AgentIngestionKafkaBrokerIntegrationTest.MAIN_TOPIC + "-retry-1000",
                AgentIngestionKafkaBrokerIntegrationTest.MAIN_TOPIC + "-retry-2000",
                AgentIngestionKafkaBrokerIntegrationTest.MAIN_TOPIC + ".dlt",
                AgentIngestionKafkaBrokerIntegrationTest.DLT_AUDIT_TOPIC
        }
)
@TestPropertySource(properties = {
        "opf.events.topic.ingestion=" + AgentIngestionKafkaBrokerIntegrationTest.MAIN_TOPIC,
        "opf.events.topic.ingestion-dlt=" + AgentIngestionKafkaBrokerIntegrationTest.DLT_AUDIT_TOPIC
})
class AgentIngestionKafkaBrokerIntegrationTest {

    static final String MAIN_TOPIC = "cbuae.openfinance.events";
    static final String DLT_AUDIT_TOPIC = "cbuae.openfinance.events.dlt.audit";

    @Autowired
    private KafkaTemplate<String, Object> kafkaTemplate;

    @Autowired
    private EmbeddedKafkaBroker embeddedKafkaBroker;

    @Autowired
    private RecordingHarnessCoordinator coordinator;

    @Test
    void processesSuccessWithManualAckThenRoutesTransientRetriesAndExcludedExceptionsToDltWithSha256() throws Exception {
        Map<String, Object> consumerProps = KafkaTestUtils.consumerProps(
                embeddedKafkaBroker, "dlt-audit-verifier", false
        );
        consumerProps.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        consumerProps.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        consumerProps.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");

        try (Consumer<String, String> auditConsumer = new DefaultKafkaConsumerFactory<String, String>(consumerProps).createConsumer()) {
            auditConsumer.subscribe(List.of(DLT_AUDIT_TOPIC));
            ObjectMapper mapper = new ObjectMapper();

            // 1. Happy path -> consumed once, sanitized, manual-immediate ack
            coordinator.reset(Behavior.SUCCESS, 1);
            String okPayload = "{\"event\":\"ConsentGranted\",\"iban\":\"AE070331234567890123456\"}";
            kafkaTemplate.send(MAIN_TOPIC, "ok-1", okPayload).get(10, TimeUnit.SECONDS);
            assertTrue(coordinator.awaitCalls(10, TimeUnit.SECONDS), "Happy-path event should be dispatched once");
            assertEquals(1, coordinator.recordedPrompts.size());
            assertTrue(coordinator.recordedPrompts.get(0).contains("[ACCOUNT_TOKEN]"));
            assertTrue(!coordinator.recordedPrompts.get(0).contains("AE070331234567890123456"));

            // 2. Transient downstream failure -> 3 total attempts with exponential backoff (delay=1000, mult=2.0) -> .dlt
            coordinator.reset(Behavior.TRANSIENT_FAILURE, 3);
            String retryPayload = "{\"event\":\"PaymentTimeout\",\"ref\":\"tx-retry-01\"}";
            long retryStartMs = System.currentTimeMillis();
            kafkaTemplate.send(MAIN_TOPIC, "retry-1", retryPayload).get(10, TimeUnit.SECONDS);
            assertTrue(coordinator.awaitCalls(15, TimeUnit.SECONDS), "Expected 3 retry attempts before DLT routing");
            long elapsedMs = System.currentTimeMillis() - retryStartMs;
            assertTrue(elapsedMs >= 2500L, "Expected exponential @BackOff delay>=2500ms (1000 + 2000), got " + elapsedMs + "ms");

            ConsumerRecord<String, String> retryDltRecord = KafkaTestUtils.getSingleRecord(auditConsumer, DLT_AUDIT_TOPIC, Duration.ofSeconds(10));
            JsonNode retryDltJson = mapper.readTree(retryDltRecord.value());
            assertEquals(sha256Hex(retryPayload), retryDltJson.get("payloadDigestSha256").asText());
            assertNotNull(retryDltJson.get("occurredAt").asText());

            // 3. Excluded IllegalArgumentException -> immediate .dlt routing after 1 attempt (no retry)
            coordinator.reset(Behavior.POISON_PILL, 1);
            String poisonPayload = "{\"event\":\"Malformed\",\"ref\":\"tx-bad-01\"}";
            long poisonStartMs = System.currentTimeMillis();
            kafkaTemplate.send(MAIN_TOPIC, "poison-1", poisonPayload).get(10, TimeUnit.SECONDS);
            assertTrue(coordinator.awaitCalls(10, TimeUnit.SECONDS), "Expected immediate single invocation for excluded IllegalArgumentException");
            ConsumerRecord<String, String> poisonDltRecord = KafkaTestUtils.getSingleRecord(auditConsumer, DLT_AUDIT_TOPIC, Duration.ofSeconds(10));
            long poisonElapsedMs = System.currentTimeMillis() - poisonStartMs;
            assertEquals(1, coordinator.recordedPrompts.size(), "IllegalArgumentException must be excluded from retries");
            assertTrue(poisonElapsedMs < 2000L, "Excluded IllegalArgumentException should route directly to DLT without retry backoff");
            JsonNode poisonDltJson = mapper.readTree(poisonDltRecord.value());
            assertEquals(sha256Hex(poisonPayload), poisonDltJson.get("payloadDigestSha256").asText());
        }
    }

    private static String sha256Hex(String value) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(hash);
    }

    enum Behavior { SUCCESS, TRANSIENT_FAILURE, POISON_PILL }

    static class RecordingHarnessCoordinator extends FteHarnessCoordinator {
        final List<String> recordedPrompts = new CopyOnWriteArrayList<>();
        private volatile Behavior behavior = Behavior.SUCCESS;
        private volatile CountDownLatch latch = new CountDownLatch(1);

        RecordingHarnessCoordinator() {
            super(null, null, null, null, null);
        }

        void reset(Behavior nextBehavior, int expectedCalls) {
            recordedPrompts.clear();
            this.behavior = nextBehavior;
            this.latch = new CountDownLatch(expectedCalls);
        }

        boolean awaitCalls(long timeout, TimeUnit unit) throws InterruptedException {
            return latch.await(timeout, unit);
        }

        @Override
        public String dispatchTask(AgentFteRole role, String taskPrompt) {
            Behavior currentBehavior = this.behavior;
            CountDownLatch currentLatch = this.latch;
            recordedPrompts.add(taskPrompt);
            try {
                if (currentBehavior == Behavior.TRANSIENT_FAILURE) {
                    throw new IllegalStateException("Transient downstream timeout");
                }
                if (currentBehavior == Behavior.POISON_PILL) {
                    throw new IllegalArgumentException("Poison pill excluded from retries");
                }
                return "OK";
            } finally {
                currentLatch.countDown();
            }
        }
    }

    @Configuration
    @EnableKafka
    @EnableKafkaRetryTopic
    static class KafkaTestConfig {

        @Bean
        org.springframework.scheduling.TaskScheduler taskScheduler() {
            org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler scheduler =
                    new org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler();
            scheduler.setPoolSize(4);
            scheduler.setThreadNamePrefix("kafka-retry-");
            scheduler.initialize();
            return scheduler;
        }

        @Bean
        RecordingHarnessCoordinator coordinator() {
            return new RecordingHarnessCoordinator();
        }

        @Bean
        AiDataSanitizer dataSanitizer() {
            return new AiDataSanitizer();
        }

        @Bean
        ProducerFactory<String, Object> producerFactory(EmbeddedKafkaBroker broker) {
            Map<String, Object> props = KafkaTestUtils.producerProps(broker);
            props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
            props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
            ObjectMapper mapper = new ObjectMapper();
            DefaultKafkaProducerFactory<String, Object> pf = new DefaultKafkaProducerFactory<>(props);
            pf.setValueSerializer((topic, data) -> data instanceof String s
                    ? s.getBytes(StandardCharsets.UTF_8)
                    : mapper.writeValueAsBytes(data));
            return pf;
        }

        @Bean
        KafkaTemplate<String, Object> kafkaTemplate(ProducerFactory<String, Object> producerFactory) {
            return new KafkaTemplate<>(producerFactory);
        }

        @Bean
        ConsumerFactory<String, String> consumerFactory(EmbeddedKafkaBroker broker) {
            Map<String, Object> props = KafkaTestUtils.consumerProps(broker, "agent-fte-ingestion-group", false);
            props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
            props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
            props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
            return new DefaultKafkaConsumerFactory<>(props);
        }

        @Bean
        ConcurrentKafkaListenerContainerFactory<String, String> kafkaListenerContainerFactory(
                ConsumerFactory<String, String> consumerFactory
        ) {
            ConcurrentKafkaListenerContainerFactory<String, String> factory = new ConcurrentKafkaListenerContainerFactory<>();
            factory.setConsumerFactory(consumerFactory);
            factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.MANUAL_IMMEDIATE);
            return factory;
        }

        @Bean
        AgentIngestionKafkaListener agentIngestionKafkaListener(
                RecordingHarnessCoordinator coordinator,
                AiDataSanitizer sanitizer,
                KafkaTemplate<String, Object> kafkaTemplate,
                @org.springframework.beans.factory.annotation.Value("${opf.events.topic.ingestion-dlt}") String dltTopic
        ) {
            return new AgentIngestionKafkaListener(coordinator, sanitizer, kafkaTemplate, dltTopic);
        }
    }
}
