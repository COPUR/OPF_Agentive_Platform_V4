package com.xbank.opf.patterns.fte.integration.adapter.in;

import com.xbank.opf.patterns.fte.AgentFteRole;
import com.xbank.opf.patterns.fte.FteHarnessCoordinator;
import com.xbank.opf.patterns.fte.config.AiPatternsModuleProperties;
import com.xbank.opf.patterns.harness.AiDataSanitizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.annotation.BackOff;
import org.springframework.kafka.annotation.DltHandler;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.annotation.RetryableTopic;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;

@Component
public class AgentIngestionKafkaListener {

    private static final Logger log = LoggerFactory.getLogger(AgentIngestionKafkaListener.class);
    private static final String DEFAULT_DLT_TOPIC = "cbuae.openfinance.events.dlt";

    private final FteHarnessCoordinator fteHarnessCoordinator;
    private final AiDataSanitizer dataSanitizer;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final String dltTopic;

    public AgentIngestionKafkaListener(FteHarnessCoordinator fteHarnessCoordinator) {
        this(fteHarnessCoordinator, new AiDataSanitizer(), null, DEFAULT_DLT_TOPIC);
    }

    public AgentIngestionKafkaListener(FteHarnessCoordinator fteHarnessCoordinator, AiDataSanitizer dataSanitizer) {
        this(fteHarnessCoordinator, dataSanitizer, null, DEFAULT_DLT_TOPIC);
    }

    @Autowired
    public AgentIngestionKafkaListener(
            FteHarnessCoordinator fteHarnessCoordinator,
            AiDataSanitizer dataSanitizer,
            @Autowired(required = false) KafkaTemplate<String, Object> kafkaTemplate,
            AiPatternsModuleProperties properties
    ) {
        this(fteHarnessCoordinator, dataSanitizer, kafkaTemplate, properties.getEvents().getTopic().getIngestionDlt());
    }

    public AgentIngestionKafkaListener(
            FteHarnessCoordinator fteHarnessCoordinator,
            AiDataSanitizer dataSanitizer,
            KafkaTemplate<String, Object> kafkaTemplate,
            String dltTopic
    ) {
        this.fteHarnessCoordinator = fteHarnessCoordinator;
        this.dataSanitizer = dataSanitizer;
        this.kafkaTemplate = kafkaTemplate;
        this.dltTopic = (dltTopic == null || dltTopic.isBlank()) ? DEFAULT_DLT_TOPIC : dltTopic;
    }

    /**
     * Backward-compatible Kafka listener entrypoint retaining sanitize + dispatch semantics.
     */
    public void consumeOpenFinanceEvent(String eventPayload) {
        try {
            processEvent(eventPayload);
        } catch (Exception e) {
            log.error("Failed to process event using AUTONOMOUS_INGESTION agent: {}", e.getMessage(), e);
            publishDeadLetter(eventPayload, e.getMessage());
        }
    }

    /**
     * Live resilient Kafka consumer with bounded exponential retry, explicit manual ack after commit,
     * and dead-letter routing.
     */
    @RetryableTopic(
            attempts = "3",
            autoCreateTopics = "false",
            dltTopicSuffix = ".dlt",
            backOff = @BackOff(delay = 1000, multiplier = 2.0),
            exclude = {IllegalArgumentException.class}
    )
    @KafkaListener(topics = "${opf.events.topic.ingestion:cbuae.openfinance.events}", groupId = "agent-fte-ingestion-group")
    public void consumeOpenFinanceEventWithAck(String eventPayload, Acknowledgment acknowledgment) {
        processEvent(eventPayload);
        if (acknowledgment != null) {
            acknowledgment.acknowledge();
        }
    }

    public void handleDeadLetter(String eventPayload, String reason) {
        handleDeadLetter(eventPayload, reason, null);
    }

    @DltHandler
    public void handleDeadLetter(
            String eventPayload,
            @Header(name = KafkaHeaders.EXCEPTION_MESSAGE, required = false) String reason,
            Acknowledgment acknowledgment
    ) {
        publishDeadLetter(eventPayload, reason == null ? "dlt-routed" : reason);
        if (acknowledgment != null) {
            acknowledgment.acknowledge();
        }
    }

    private void processEvent(String eventPayload) {
        log.info("Received OpenFinance event from Kafka. Dispatching to AUTONOMOUS_INGESTION agent...");
        String sanitizedPayload = dataSanitizer.sanitize(eventPayload);
        String prompt = "Review the following incoming webhook payload for CBUAE open finance compliance and ingest the data into the semantic cache:\n" + sanitizedPayload;
        String aiResponse = fteHarnessCoordinator.dispatchTask(AgentFteRole.AUTONOMOUS_INGESTION, prompt);
        log.info("AUTONOMOUS_INGESTION agent processed event successfully. AI Response: {}", aiResponse);
    }

    private void publishDeadLetter(String rawPayload, String reason) {
        String digest = sha256Hex(rawPayload == null ? "" : rawPayload);
        log.warn("Routing ingestion event digest={} to DLT={} reason={}", digest, dltTopic, reason);
        if (kafkaTemplate != null) {
            kafkaTemplate.send(dltTopic, Map.of(
                    "payloadDigestSha256", digest,
                    "reason", reason == null ? "unknown" : reason,
                    "occurredAt", Instant.now().toString()
            ));
        }
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
