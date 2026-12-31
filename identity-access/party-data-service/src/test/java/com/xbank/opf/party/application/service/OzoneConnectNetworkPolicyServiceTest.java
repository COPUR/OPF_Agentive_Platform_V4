package com.xbank.opf.party.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.xbank.opf.party.domain.model.OzoneConnectAccessContext;
import com.xbank.opf.party.domain.model.OzoneConnectAccessDecision;
import com.xbank.opf.party.domain.model.OzoneConnectAccessDeniedException;
import com.xbank.opf.party.domain.model.OzoneConnectAllowlistAuditRecord;
import com.xbank.opf.party.domain.model.OzoneConnectAllowlistPolicy;
import com.xbank.opf.party.domain.model.OzoneConnectEnvironment;
import com.xbank.opf.party.domain.model.OzoneConnectSecurityValidationReport;
import com.xbank.opf.party.domain.model.OzoneConnectSecurityValidationRequest;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryOzoneConnectAllowlistAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryOzoneConnectSecurityValidationStoreAdapter;
import com.xbank.opf.party.infrastructure.config.PartyModuleProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.Configuration;

/**
 * OPF-141 unit, domain policy, config validation, hash-chain concurrency, and I/O budget tests
 * for Nebras Ozone Connect mandatory API Hub egress IP allowlisting and Security Validation pen-test suite.
 */
class OzoneConnectNetworkPolicyServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-31T21:15:00Z");
    private static final String C4_SUBJECT = "CN=c4.apihub.nebras-open-finance.ae,O=Nebras Open Finance,C=AE";
    private static final String TF_TPP_SUBJECT = "CN=tpp.participant.trustframework.ae,O=Regulated TPP,C=AE";
    private static final String KONG_SPIFFE = "spiffe://cluster.local/ns/opf-sandbox/sa/kong-gateway";

    @Configuration
    @EnableConfigurationProperties(PartyModuleProperties.class)
    static class OzoneConnectPropertiesValidationConfig {
    }

    @Test
    void acceptsPublishedPreProdAndProdApiHubEgressIpsWithPinnedC4CertificateAndAuditsDecision() {
        InMemoryOzoneConnectAllowlistAuditAdapter auditAdapter = new InMemoryOzoneConnectAllowlistAuditAdapter();
        InMemoryOzoneConnectSecurityValidationStoreAdapter storeAdapter =
                new InMemoryOzoneConnectSecurityValidationStoreAdapter();

        OzoneConnectAllowlistPolicy preProdPolicy = new OzoneConnectAllowlistPolicy(
                true,
                OzoneConnectEnvironment.PRE_PRODUCTION,
                Set.of("20.233.146.165"),
                Set.of(),
                true,
                Set.of(KONG_SPIFFE),
                true,
                Set.of(C4_SUBJECT),
                Set.of("nebras-api-hub-c4"),
                Set.of("/open-banking/", "/souq/", "/ozone-connect/"),
                50
        );
        OzoneConnectNetworkPolicyService service = new OzoneConnectNetworkPolicyService(
                preProdPolicy,
                auditAdapter,
                storeAdapter,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );

        OzoneConnectAccessDecision decision = service.evaluateAccess(new OzoneConnectAccessContext(
                "20.233.146.165",
                null,
                null,
                "GET",
                "/open-banking/v3.1/aisp/accounts",
                true,
                C4_SUBJECT,
                "nebras-api-hub-c4",
                true,
                KONG_SPIFFE,
                "corr-141-preprod-ok"
        ));

        assertThat(decision.allowed()).isTrue();
        assertThat(decision.reasonCode()).isEqualTo("ALLOWED_API_HUB_EGRESS");
        assertThat(decision.auditSequence()).isEqualTo(1L);
        assertThat(decision.auditHash()).hasSize(64);
        assertThat(service.verifyAuditIntegrity()).isTrue();

        OzoneConnectAllowlistPolicy prodPolicy = new OzoneConnectAllowlistPolicy(
                true,
                OzoneConnectEnvironment.PRODUCTION,
                Set.of("20.233.220.125"),
                Set.of(),
                true,
                Set.of(KONG_SPIFFE),
                true,
                Set.of(C4_SUBJECT),
                Set.of("nebras-api-hub-c4"),
                Set.of("/open-banking/", "/souq/", "/ozone-connect/"),
                50
        );
        OzoneConnectNetworkPolicyService prodService = new OzoneConnectNetworkPolicyService(
                prodPolicy,
                auditAdapter,
                storeAdapter,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );

        OzoneConnectAccessDecision prodDecision = prodService.evaluateAccess(new OzoneConnectAccessContext(
                "20.233.220.125",
                null,
                null,
                "POST",
                "/open-banking/v3.1/pisp/consents/c-1/payments",
                true,
                C4_SUBJECT,
                "nebras-api-hub-c4",
                true,
                KONG_SPIFFE,
                "corr-141-prod-ok"
        ));
        assertThat(prodDecision.allowed()).isTrue();
        assertThat(prodDecision.auditSequence()).isEqualTo(2L);
        assertThat(prodService.verifyAuditIntegrity()).isTrue();

        // Policy guard and normalization edge coverage
        assertThat(OzoneConnectAllowlistPolicy.isStrictHostIpv4(null)).isFalse();
        assertThat(OzoneConnectAllowlistPolicy.isStrictHostIpv4("   ")).isFalse();
        assertThat(OzoneConnectAllowlistPolicy.isStrictHostIpv4("0.0.0.0")).isFalse();
        assertThat(OzoneConnectAllowlistPolicy.isStrictHostIpv4("255.255.255.255")).isFalse();
        assertThat(OzoneConnectAllowlistPolicy.normalizeHostIpv4("20.233.146.165/32")).isEqualTo("20.233.146.165");
        assertThatThrownBy(() -> OzoneConnectAllowlistPolicy.normalizeHostIpv4("0.0.0.0/0"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OzoneConnectAllowlistPolicy(
                true, OzoneConnectEnvironment.PRODUCTION, Set.of("20.233.146.165"), Set.of(),
                false, Set.of(), false, Set.of(), Set.of(), Set.of("/open-banking/"), 50
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OzoneConnectAllowlistPolicy(
                true, OzoneConnectEnvironment.PRE_PRODUCTION, Set.of("20.233.220.125"), Set.of(),
                false, Set.of(), false, Set.of(), Set.of(), Set.of("/open-banking/"), 50
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OzoneConnectAllowlistPolicy(
                true, OzoneConnectEnvironment.SANDBOX, Set.of(), Set.of(),
                false, Set.of(), false, Set.of(), Set.of(), Set.of("/open-banking/"), 50
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OzoneConnectAllowlistPolicy(
                false, OzoneConnectEnvironment.SANDBOX, Set.of(), Set.of(),
                false, Set.of(), false, Set.of(), Set.of(), Set.of("/open-banking/"), 0
        )).isInstanceOf(IllegalArgumentException.class);
        OzoneConnectAllowlistPolicy jwtPinnedOnly = new OzoneConnectAllowlistPolicy(
                true, OzoneConnectEnvironment.SANDBOX, Set.of("20.233.146.165"), Set.of(),
                false, Set.of(), true, Set.of(), Set.of("nebras-api-hub-c4"), Set.of("/open-banking/"), 10
        );
        assertThat(jwtPinnedOnly.coversPath("")).isFalse();
        assertThat(jwtPinnedOnly.isAllowlistedSourceIp(null)).isFalse();
        assertThat(jwtPinnedOnly.isPrimaryApiHubEgressIp(null)).isFalse();
        assertThat(jwtPinnedOnly.isTemporaryTesterIp(null)).isFalse();
        assertThat(jwtPinnedOnly.isTrustedEdgePrincipal("any-gateway")).isTrue();
        assertThat(jwtPinnedOnly.matchesPinnedApiHubIdentity(null, "nebras-api-hub-c4")).isTrue();
        assertThat(jwtPinnedOnly.matchesPinnedApiHubIdentity(null, "wrong-subject")).isFalse();
    }

    @Test
    void rejectsNonAllowlistedIpSpoofedForwardedHeadersDirectOriginAndUnpinnedIdentityFailClosed() {
        InMemoryOzoneConnectAllowlistAuditAdapter auditAdapter = new InMemoryOzoneConnectAllowlistAuditAdapter();
        InMemoryOzoneConnectSecurityValidationStoreAdapter storeAdapter =
                new InMemoryOzoneConnectSecurityValidationStoreAdapter();
        OzoneConnectAllowlistPolicy policy = new OzoneConnectAllowlistPolicy(
                true,
                OzoneConnectEnvironment.PRE_PRODUCTION,
                Set.of("20.233.146.165"),
                Set.of(),
                true,
                Set.of(KONG_SPIFFE),
                true,
                Set.of(C4_SUBJECT),
                Set.of("nebras-api-hub-c4"),
                Set.of("/open-banking/", "/souq/", "/ozone-connect/"),
                50
        );
        OzoneConnectNetworkPolicyService service = new OzoneConnectNetworkPolicyService(
                policy,
                auditAdapter,
                storeAdapter,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );

        // 1. Non-allowlisted IP blocked even with valid Trust Framework cert
        assertThatThrownBy(() -> service.evaluateAccess(new OzoneConnectAccessContext(
                "198.51.100.12",
                null,
                null,
                "GET",
                "/open-banking/v3.1/aisp/accounts",
                true,
                TF_TPP_SUBJECT,
                "tpp-tf-01",
                true,
                KONG_SPIFFE,
                "corr-141-block-1"
        )))
                .isInstanceOf(OzoneConnectAccessDeniedException.class)
                .satisfies(ex -> {
                    OzoneConnectAccessDeniedException denied = (OzoneConnectAccessDeniedException) ex;
                    assertThat(denied.reasonCode()).isEqualTo("SOURCE_IP_NOT_ALLOWLISTED");
                    assertThat(denied.httpStatus()).isEqualTo(403);
                    assertThat(denied.auditHash()).hasSize(64);
                });

        // 2. X-Forwarded-For spoofing allowlisted IP from non-allowlisted real peer IP is blocked
        assertThatThrownBy(() -> service.evaluateAccess(new OzoneConnectAccessContext(
                "198.51.100.99",
                "20.233.146.165",
                "20.233.146.165",
                "GET",
                "/open-banking/v3.1/aisp/accounts",
                true,
                C4_SUBJECT,
                "nebras-api-hub-c4",
                true,
                KONG_SPIFFE,
                "corr-141-spoof-2"
        )))
                .isInstanceOf(OzoneConnectAccessDeniedException.class)
                .extracting(ex -> ((OzoneConnectAccessDeniedException) ex).reasonCode())
                .isEqualTo("SOURCE_IP_SPOOFING_ATTEMPT_BLOCKED");

        // 3. Direct origin call without edge gateway attestation is rejected as unreachable
        assertThatThrownBy(() -> service.evaluateAccess(new OzoneConnectAccessContext(
                "20.233.146.165",
                null,
                null,
                "GET",
                "/open-banking/v3.1/aisp/accounts",
                true,
                C4_SUBJECT,
                "nebras-api-hub-c4",
                false,
                null,
                "corr-141-direct-3"
        )))
                .isInstanceOf(OzoneConnectAccessDeniedException.class)
                .extracting(ex -> ((OzoneConnectAccessDeniedException) ex).reasonCode())
                .isEqualTo("DIRECT_ORIGIN_ACCESS_BLOCKED");

        // 4. Untrusted mesh SPIFFE principal attempting to spoof edge gateway attestation is rejected
        assertThatThrownBy(() -> service.evaluateAccess(new OzoneConnectAccessContext(
                "20.233.146.165",
                null,
                null,
                "GET",
                "/open-banking/v3.1/aisp/accounts",
                true,
                C4_SUBJECT,
                "nebras-api-hub-c4",
                true,
                "spiffe://cluster.local/ns/default/sa/rogue-caller",
                "corr-141-spiffe-4"
        )))
                .isInstanceOf(OzoneConnectAccessDeniedException.class)
                .extracting(ex -> ((OzoneConnectAccessDeniedException) ex).reasonCode())
                .isEqualTo("DIRECT_ORIGIN_ACCESS_BLOCKED");

        // 5. Allowlisted IP without mTLS certificate on Open Finance API is rejected (403 fail-closed)
        assertThatThrownBy(() -> service.evaluateAccess(new OzoneConnectAccessContext(
                "20.233.146.165",
                null,
                null,
                "GET",
                "/open-banking/v3.1/aisp/accounts",
                false,
                null,
                null,
                true,
                KONG_SPIFFE,
                "corr-141-nomtls-5"
        )))
                .isInstanceOf(OzoneConnectAccessDeniedException.class)
                .extracting(ex -> ((OzoneConnectAccessDeniedException) ex).reasonCode())
                .isEqualTo("MTLS_CLIENT_CERTIFICATE_REQUIRED");

        // 6. Allowlisted IP with non-API-Hub certificate when API Hub pinning is enabled is rejected
        assertThatThrownBy(() -> service.evaluateAccess(new OzoneConnectAccessContext(
                "20.233.146.165",
                null,
                null,
                "GET",
                "/open-banking/v3.1/aisp/accounts",
                true,
                TF_TPP_SUBJECT,
                "other-tpp-subject",
                true,
                KONG_SPIFFE,
                "corr-141-pinning-6"
        )))
                .isInstanceOf(OzoneConnectAccessDeniedException.class)
                .extracting(ex -> ((OzoneConnectAccessDeniedException) ex).reasonCode())
                .isEqualTo("API_HUB_IDENTITY_PINNING_FAILED");

        assertThat(service.verifyAuditIntegrity()).isTrue();
        assertThat(service.getRecentAuditTrail(20)).hasSize(6);
    }

    @Test
    void executesPenTestSecurityValidationTests1To4IdempotentlyAndRejectsConflictingIdempotencyPayload() {
        InMemoryOzoneConnectAllowlistAuditAdapter auditAdapter = new InMemoryOzoneConnectAllowlistAuditAdapter();
        InMemoryOzoneConnectSecurityValidationStoreAdapter storeAdapter =
                new InMemoryOzoneConnectSecurityValidationStoreAdapter();
        OzoneConnectAllowlistPolicy policy = new OzoneConnectAllowlistPolicy(
                true,
                OzoneConnectEnvironment.PRODUCTION,
                Set.of("20.233.220.125"),
                Set.of("198.51.100.250"),
                true,
                Set.of(KONG_SPIFFE),
                true,
                Set.of(C4_SUBJECT),
                Set.of("nebras-api-hub-c4"),
                Set.of("/open-banking/", "/souq/", "/ozone-connect/"),
                50
        );
        OzoneConnectNetworkPolicyService service = new OzoneConnectNetworkPolicyService(
                policy,
                auditAdapter,
                storeAdapter,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );

        OzoneConnectSecurityValidationRequest request = new OzoneConnectSecurityValidationRequest(
                "idem-secval-001",
                "203.0.113.77",
                "198.51.100.250",
                C4_SUBJECT,
                TF_TPP_SUBJECT,
                "corr-secval-001"
        );

        OzoneConnectSecurityValidationReport report = service.runSecurityValidation(request);
        assertThat(report.allTestsPassed()).isTrue();
        assertThat(report.idempotentReplay()).isFalse();
        assertThat(report.environment()).isEqualTo(OzoneConnectEnvironment.PRODUCTION);
        assertThat(report.results()).hasSize(4);
        assertThat(report.results().get(0).testId()).isEqualTo("SEC-VAL-01");
        assertThat(report.results().get(0).outcomeCode()).isEqualTo("SOURCE_IP_NOT_ALLOWLISTED");
        assertThat(report.results().get(1).testId()).isEqualTo("SEC-VAL-02");
        assertThat(report.results().get(1).outcomeCode()).isEqualTo("MTLS_CLIENT_CERTIFICATE_REQUIRED");
        assertThat(report.results().get(2).testId()).isEqualTo("SEC-VAL-03");
        assertThat(report.results().get(2).outcomeCode()).isEqualTo("CONNECTIVITY_CHECK_MTLS_REQUIRED");
        assertThat(report.results().get(3).testId()).isEqualTo("SEC-VAL-04");
        assertThat(report.results().get(3).outcomeCode()).isEqualTo("UNKNOWN_OZONE_CONNECT_PATH_REJECTED");

        int auditSizeAfterFirst = service.getRecentAuditTrail(50).size();
        OzoneConnectSecurityValidationReport replay = service.runSecurityValidation(request);
        assertThat(replay.idempotentReplay()).isTrue();
        assertThat(replay.validationRunId()).isEqualTo(report.validationRunId());
        assertThat(service.getRecentAuditTrail(50)).hasSize(auditSizeAfterFirst);

        // Reusing same Idempotency-Key with different parameters must fail closed with 409 conflict
        assertThatThrownBy(() -> service.runSecurityValidation(new OzoneConnectSecurityValidationRequest(
                "idem-secval-001",
                "203.0.113.88",
                "198.51.100.250",
                C4_SUBJECT,
                TF_TPP_SUBJECT,
                "corr-secval-conflict"
        )))
                .isInstanceOf(OzoneConnectAccessDeniedException.class)
                .satisfies(ex -> {
                    OzoneConnectAccessDeniedException conflict = (OzoneConnectAccessDeniedException) ex;
                    assertThat(conflict.httpStatus()).isEqualTo(409);
                    assertThat(conflict.reasonCode()).isEqualTo("IDEMPOTENCY_KEY_PAYLOAD_CONFLICT");
                });
    }

    @Test
    void singleValidatedConfigLoaderRejectsMissingMalformedWildcardOrWrongEnvironmentEgressIps() {
        // 1. Empty allowlist when enabled -> fails startup
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(OzoneConnectPropertiesValidationConfig.class)
                .withPropertyValues(
                        "opf.ozone-connect.enabled=true",
                        "opf.ozone-connect.environment=PRE_PRODUCTION",
                        "opf.ozone-connect.allowed-egress-ips="
                )
                .run(context -> {
                    assertThat(context.getStartupFailure()).isNotNull();
                    assertThat(rootCause(context.getStartupFailure())).isInstanceOf(BindValidationException.class);
                });

        // 2. Malformed IP / wildcard CIDR 0.0.0.0/0 -> fails startup
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(OzoneConnectPropertiesValidationConfig.class)
                .withPropertyValues(
                        "opf.ozone-connect.enabled=true",
                        "opf.ozone-connect.environment=PRODUCTION",
                        "opf.ozone-connect.allowed-egress-ips[0]=not-an-ip"
                )
                .run(context -> {
                    assertThat(context.getStartupFailure()).isNotNull();
                    assertThat(rootCause(context.getStartupFailure())).isInstanceOf(BindValidationException.class);
                });

        // 3. Cross-environment egress IP mismatch (pre-prod IP configured in PRODUCTION) -> fails startup
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(OzoneConnectPropertiesValidationConfig.class)
                .withPropertyValues(
                        "opf.ozone-connect.enabled=true",
                        "opf.ozone-connect.environment=PRODUCTION",
                        "opf.ozone-connect.allowed-egress-ips[0]=20.233.146.165"
                )
                .run(context -> {
                    assertThat(context.getStartupFailure()).isNotNull();
                    assertThat(rootCause(context.getStartupFailure())).isInstanceOf(BindValidationException.class);
                });

        // 4. Valid PRODUCTION config with 20.233.220.125 binds cleanly
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(OzoneConnectPropertiesValidationConfig.class)
                .withPropertyValues(
                        "opf.ozone-connect.enabled=true",
                        "opf.ozone-connect.environment=PRODUCTION",
                        "opf.ozone-connect.allowed-egress-ips[0]=20.233.220.125"
                )
                .run(context -> {
                    assertThat(context.getStartupFailure()).isNull();
                    PartyModuleProperties props = context.getBean(PartyModuleProperties.class);
                    assertThat(props.getOzoneConnect().isEnabled()).isTrue();
                    assertThat(props.getOzoneConnect().getAllowedEgressIps()).containsExactly("20.233.220.125");
                });
    }

    @Test
    void maintainsHashChainIntegrityUnderConcurrentEvaluationsAndStaysWithinIoAndLatencyBudget() throws Exception {
        InMemoryOzoneConnectAllowlistAuditAdapter auditAdapter = new InMemoryOzoneConnectAllowlistAuditAdapter();
        InMemoryOzoneConnectSecurityValidationStoreAdapter storeAdapter =
                new InMemoryOzoneConnectSecurityValidationStoreAdapter();
        OzoneConnectAllowlistPolicy policy = new OzoneConnectAllowlistPolicy(
                true,
                OzoneConnectEnvironment.PRE_PRODUCTION,
                Set.of("20.233.146.165"),
                Set.of(),
                false,
                Set.of(KONG_SPIFFE),
                false,
                Set.of(),
                Set.of(),
                Set.of("/open-banking/", "/souq/", "/ozone-connect/"),
                25
        );
        OzoneConnectNetworkPolicyService service = new OzoneConnectNetworkPolicyService(
                policy,
                auditAdapter,
                storeAdapter,
                Clock.systemUTC()
        );

        int workers = 16;
        CountDownLatch startLatch = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        try {
            List<? extends Future<?>> futures = java.util.stream.IntStream.range(0, workers)
                    .mapToObj(idx -> pool.submit(() -> {
                        try {
                            startLatch.await();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        String ip = (idx % 2 == 0) ? "20.233.146.165" : "198.51.100." + (idx + 1);
                        try {
                            service.evaluateAccess(new OzoneConnectAccessContext(
                                    ip,
                                    "20.233.146.165",
                                    null,
                                    "GET",
                                    "/open-banking/v3.1/aisp/accounts",
                                    true,
                                    C4_SUBJECT,
                                    "nebras-api-hub-c4",
                                    true,
                                    KONG_SPIFFE,
                                    "corr-conc-" + idx
                            ));
                        } catch (OzoneConnectAccessDeniedException ignored) {
                            // Expected for odd workers
                        }
                    }))
                    .toList();
            long startNs = System.nanoTime();
            startLatch.countDown();
            for (Future<?> f : futures) {
                f.get(5, TimeUnit.SECONDS);
            }
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs);
            assertThat(elapsedMs).isLessThanOrEqualTo(250L);
        } finally {
            pool.shutdownNow();
        }

        assertThat(service.verifyAuditIntegrity()).isTrue();
        assertThat(auditAdapter.findAll()).hasSize(workers);
        // Bounded read cap enforced by maxAuditReturnItems=25 and explicit limit
        assertThat(service.getRecentAuditTrail(5)).hasSize(5);

        // Layer 1 static check: no unbounded filesystem scans on hot path
        List<Path> hotPathFiles = List.of(
                Path.of("src/main/java/com/xbank/opf/party/application/service/OzoneConnectNetworkPolicyService.java"),
                Path.of("src/main/java/com/xbank/opf/party/infrastructure/config/security/OzoneConnectIpAllowlistFilter.java"),
                Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/OzoneConnectSecurityValidationController.java")
        );
        for (Path p : hotPathFiles) {
            if (Files.isRegularFile(p)) {
                String src = Files.readString(p);
                assertThat(src)
                        .doesNotContain("Files.walk(")
                        .doesNotContain("Files.list(")
                        .doesNotContain(".listFiles(");
            }
        }
    }

    private static Throwable rootCause(Throwable t) {
        Throwable cur = t;
        while (cur.getCause() != null) {
            cur = cur.getCause();
        }
        return cur;
    }
}
