# OPF-12 (OPF4-T06): Kafka Retry/DLT Broker Config & Temporal Saga Compensation

## Changes
- `ai-patterns/src/main/resources/application.yml`:
  - Configures idempotent producer (`acks: all`, `enable.idempotence: true`), manual consumer offset control (`enable-auto-commit: false`, `ack-mode: manual-immediate`, `CooperativeStickyAssignor`), and Micrometer/OpenTelemetry Kafka tracing (`observation-enabled: true`).
  - Declares `opf.events.topic.ingestion` & `opf.events.topic.ingestion-dlt`.
- `AgentIngestionKafkaListener` & `AgentFteKafkaListener`:
  - Wires `@RetryableTopic(attempts = "3", autoCreateTopics = "false", dltTopicSuffix = ".dlt", backoff = @Backoff(delay = 1000, multiplier = 2.0), exclude = {IllegalArgumentException.class})`, manual `Acknowledgment` commit strictly after success (and on `@DltHandler` + `AgentFteKafkaListener.consumeTask`), and `@DltHandler` routing SHA-256 payload digests (no raw PII) to `cbuae.openfinance.events.dlt` once retries exhaust or poison pills fail.
- `SdlcCompensationActivities`, `SdlcCompensationActivitiesImpl` & `SdlcArchitectureWorkflowImpl`:
  - Configures bounded `RetryOptions` (`maximumAttempts=3`, `backoffCoefficient=2.0`), Temporal `Saga` reverse-order compensation (`slack-collaboration`, `jira-approval`, `confluence-publication`) when downstream execution fails, and an idempotent Spring `@Component` compensation activity implementation.
