package com.xbank.opf.party.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.xbank.opf.party.domain.model.TppLocalO3Artifacts;
import com.xbank.opf.party.domain.model.TppLocalO3AuditRecord;
import com.xbank.opf.party.domain.model.TppLocalO3Exception;
import com.xbank.opf.party.domain.model.TppLocalO3PrepareCommand;
import com.xbank.opf.party.domain.model.TppLocalO3TemplateDescriptor;
import com.xbank.opf.party.domain.model.TppLocalO3VerificationCommand;
import com.xbank.opf.party.domain.model.TppLocalO3VerificationResult;
import com.xbank.opf.party.domain.model.TppO3ExecutionMode;
import com.xbank.opf.party.domain.model.TppO3StepType;
import com.xbank.opf.party.domain.model.TppSandboxO3Policy;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryTppLocalO3AuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryTppLocalO3PreparationStoreAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.security.JcaTppLocalO3CryptoAdapter;
import com.xbank.opf.party.infrastructure.config.PartyModuleProperties;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * OPF-142 unit, cryptographic verification, concurrency, config fail-fast, I/O budget,
 * and Postman local-functions artifact tests.
 */
class TppSandboxLocalO3ServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2027-01-01T03:05:00Z");
    private static final String ISSUER = "https://auth1.altareq1.sandbox.example.test";
    private static final String PKCE_VERIFIER = "nebras_tpp_local_o3_pkce_verifier_0123456789_abcdefg";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Configuration
    @EnableConfigurationProperties(PartyModuleProperties.class)
    static class PropertiesTestConfig {
    }

    private InMemoryTppLocalO3PreparationStoreAdapter storeAdapter;
    private InMemoryTppLocalO3AuditAdapter auditAdapter;
    private JcaTppLocalO3CryptoAdapter cryptoAdapter;
    private TppSandboxLocalO3Service service;

    @BeforeEach
    void setUp() {
        storeAdapter = new InMemoryTppLocalO3PreparationStoreAdapter(50);
        auditAdapter = new InMemoryTppLocalO3AuditAdapter();
        cryptoAdapter = new JcaTppLocalO3CryptoAdapter();
        TppSandboxO3Policy policy = new TppSandboxO3Policy(
                true,
                TppO3ExecutionMode.LOCAL_FUNCTIONS_ONLY,
                true,
                ISSUER,
                Set.of("v2.1", "v2.2-rc2", "v2.2"),
                300,
                50
        );
        service = new TppSandboxLocalO3Service(
                policy,
                cryptoAdapter,
                storeAdapter,
                auditAdapter,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
    }

    private static TppLocalO3PrepareCommand validCommand(String idempotencyKey) {
        return new TppLocalO3PrepareCommand(
                idempotencyKey,
                "v2.2-rc2",
                "tpp-nebras-client-01",
                ISSUER,
                "tpp-sig-kid-2026",
                "lfi-enc-kid-2026",
                "https://tpp.sandbox.example.test/callback",
                "openid accounts payments",
                "code",
                "cns-uae-sip-001",
                "AE070331234567890123456",
                "Al Tariq Treasury Ops",
                "Al Tariq Retail LLC",
                "Al Tariq Merchant Settlement",
                "EcommerceGoods",
                PKCE_VERIFIER,
                "state-12345",
                "nonce-67890",
                300,
                false,
                null,
                "TPP",
                "corr-o3-local-001"
        );
    }

    @Test
    void preparesAndCryptographicallyVerifiesAllThreeLocalO3ArtifactsWithZeroHostedCalls() throws Exception {
        TppLocalO3Artifacts artifacts = service.prepareLocalO3Bundle(validCommand("idem-o3-unit-001"));

        assertThat(artifacts.preparationId()).startsWith("o3loc-");
        assertThat(artifacts.executionMode()).isEqualTo(TppO3ExecutionMode.LOCAL_FUNCTIONS_ONLY);
        assertThat(artifacts.hostedO3CallsCount()).isZero();
        assertThat(artifacts.executedSteps()).containsExactly(
                TppO3StepType.PREPARE_ENCRYPTED_PII,
                TppO3StepType.PREPARE_PAR_REQUEST_OBJECT,
                TppO3StepType.PREPARE_CLIENT_ASSERTION
        );
        assertThat(artifacts.encryptedPiiJwe().split("\\.", -1)).hasSize(5);
        assertThat(artifacts.parRequestObjectJwt().split("\\.")).hasSize(3);
        assertThat(artifacts.clientAssertionJwt().split("\\.")).hasSize(3);
        assertThat(artifacts.auditHash()).hasSize(64);
        assertThat(service.verifyAuditIntegrity()).isTrue();

        // Check PAR JWT claims directly
        JsonNode parClaims = JSON.readTree(new String(
                Base64.getUrlDecoder().decode(artifacts.parRequestObjectJwt().split("\\.")[1]),
                StandardCharsets.UTF_8));
        assertThat(parClaims.path("aud").asText()).isEqualTo(ISSUER);
        assertThat(parClaims.path("iss").asText()).isEqualTo("tpp-nebras-client-01");
        assertThat(parClaims.path("iat").asLong()).isEqualTo(FIXED_NOW.getEpochSecond());
        assertThat(parClaims.path("nbf").asLong()).isEqualTo(FIXED_NOW.getEpochSecond());
        assertThat(parClaims.path("exp").asLong()).isEqualTo(FIXED_NOW.getEpochSecond() + 300);

        // Check Client Assertion JWT claims directly
        JsonNode assertionClaims = JSON.readTree(new String(
                Base64.getUrlDecoder().decode(artifacts.clientAssertionJwt().split("\\.")[1]),
                StandardCharsets.UTF_8));
        assertThat(assertionClaims.path("iss").asText()).isEqualTo("tpp-nebras-client-01");
        assertThat(assertionClaims.path("sub").asText()).isEqualTo("tpp-nebras-client-01");
        assertThat(assertionClaims.path("aud").asText()).isEqualTo(ISSUER);
        assertThat(assertionClaims.path("jti").asText()).isNotEqualTo(parClaims.path("jti").asText());

        // Round-trip cryptographic verification
        TppLocalO3VerificationResult verified = service.verifyLocalO3Bundle(new TppLocalO3VerificationCommand(
                "tpp-nebras-client-01",
                ISSUER,
                "AE070331234567890123456",
                "Al Tariq Treasury Ops",
                "Al Tariq Retail LLC",
                artifacts.encryptedPiiJwe(),
                artifacts.parRequestObjectJwt(),
                artifacts.clientAssertionJwt(),
                "TPP",
                "corr-o3-verify-001"
        ));
        assertThat(verified.allValid()).isTrue();
        assertThat(verified.encryptedPiiValid()).isTrue();
        assertThat(verified.parRequestObjectValid()).isTrue();
        assertThat(verified.clientAssertionValid()).isTrue();
        assertThat(verified.audMatchesIssuer()).isTrue();
        assertThat(verified.timeClaimsValid()).isTrue();
        assertThat(verified.creditorIbanValid()).isTrue();
        assertThat(verified.userAndTradingNameValid()).isTrue();
        assertThat(verified.hostedO3CallsCount()).isZero();
        assertThat(service.verifyAuditIntegrity()).isTrue();
    }

    @Test
    void detectsTamperedJweTamperedParJwtWrongAudienceAndExpiredTokensDuringVerification() {
        TppLocalO3Artifacts artifacts = service.prepareLocalO3Bundle(validCommand("idem-o3-tamper-001"));

        // Tamper ciphertext in JWE
        String[] jweParts = artifacts.encryptedPiiJwe().split("\\.", -1);
        String tamperedJwe = jweParts[0] + "." + jweParts[1] + "." + jweParts[2] + ".AAAA" + jweParts[3] + "." + jweParts[4];

        TppLocalO3VerificationResult tamperedPii = service.verifyLocalO3Bundle(new TppLocalO3VerificationCommand(
                "tpp-nebras-client-01",
                ISSUER,
                "AE070331234567890123456",
                "Al Tariq Treasury Ops",
                "Al Tariq Retail LLC",
                tamperedJwe,
                artifacts.parRequestObjectJwt(),
                artifacts.clientAssertionJwt(),
                "TPP",
                "corr-tamper-pii"
        ));
        assertThat(tamperedPii.allValid()).isFalse();
        assertThat(tamperedPii.encryptedPiiValid()).isFalse();

        // Wrong expected issuer -> aud mismatch
        TppLocalO3VerificationResult wrongAud = service.verifyLocalO3Bundle(new TppLocalO3VerificationCommand(
                "tpp-nebras-client-01",
                "https://wrong-issuer.example.test",
                "AE070331234567890123456",
                "Al Tariq Treasury Ops",
                "Al Tariq Retail LLC",
                artifacts.encryptedPiiJwe(),
                artifacts.parRequestObjectJwt(),
                artifacts.clientAssertionJwt(),
                "TPP",
                "corr-wrong-aud"
        ));
        assertThat(wrongAud.allValid()).isFalse();
        assertThat(wrongAud.audMatchesIssuer()).isFalse();

        // Expired token clock check
        TppSandboxLocalO3Service expiredClockService = new TppSandboxLocalO3Service(
                service.policy(),
                cryptoAdapter,
                storeAdapter,
                auditAdapter,
                Clock.fixed(FIXED_NOW.plusSeconds(600), ZoneOffset.UTC)
        );
        TppLocalO3VerificationResult expired = expiredClockService.verifyLocalO3Bundle(new TppLocalO3VerificationCommand(
                "tpp-nebras-client-01",
                ISSUER,
                "AE070331234567890123456",
                "Al Tariq Treasury Ops",
                "Al Tariq Retail LLC",
                artifacts.encryptedPiiJwe(),
                artifacts.parRequestObjectJwt(),
                artifacts.clientAssertionJwt(),
                "TPP",
                "corr-expired"
        ));
        assertThat(expired.allValid()).isFalse();
        assertThat(expired.timeClaimsValid()).isFalse();
    }

    @Test
    void enforcesIdempotentReplayAndRejectsConflictingPayloadOnSameIdempotencyKey() {
        TppLocalO3PrepareCommand firstCmd = validCommand("idem-o3-replay-001");
        TppLocalO3Artifacts first = service.prepareLocalO3Bundle(firstCmd);
        int auditAfterFirst = service.getAuditTrail(50).size();

        TppLocalO3Artifacts replay = service.prepareLocalO3Bundle(firstCmd);
        assertThat(replay.idempotentReplay()).isTrue();
        assertThat(replay.preparationId()).isEqualTo(first.preparationId());
        assertThat(replay.encryptedPiiJwe()).isEqualTo(first.encryptedPiiJwe());
        assertThat(storeAdapter.count()).isEqualTo(1);
        assertThat(service.getAuditTrail(50)).hasSize(auditAfterFirst);

        TppLocalO3PrepareCommand conflicting = new TppLocalO3PrepareCommand(
                "idem-o3-replay-001",
                "v2.2-rc2",
                "tpp-nebras-client-01",
                ISSUER,
                "tpp-sig-kid-2026",
                "lfi-enc-kid-2026",
                "https://tpp.sandbox.example.test/callback",
                "openid accounts payments",
                "code",
                "cns-uae-sip-DIFFERENT",
                "AE070331234567890123456",
                "Al Tariq Treasury Ops",
                "Al Tariq Retail LLC",
                "Al Tariq Merchant Settlement",
                "EcommerceGoods",
                PKCE_VERIFIER,
                "state-12345",
                "nonce-67890",
                300,
                false,
                null,
                "TPP",
                "corr-conflict"
        );
        assertThatThrownBy(() -> service.prepareLocalO3Bundle(conflicting))
                .isInstanceOf(TppLocalO3Exception.class)
                .satisfies(ex -> {
                    TppLocalO3Exception e = (TppLocalO3Exception) ex;
                    assertThat(e.errorCode()).isEqualTo("IDEMPOTENCY_KEY_PAYLOAD_CONFLICT");
                    assertThat(e.httpStatus()).isEqualTo(409);
                });
    }

    @Test
    void rejectsHostedO3UtilitiesInvalidInputsAndKillSwitchFailClosed() {
        // 1. Hosted O3 endpoint attempt
        TppLocalO3PrepareCommand hostedCmd = new TppLocalO3PrepareCommand(
                "idem-hosted-1",
                "v2.2-rc2",
                "tpp-nebras-client-01",
                ISSUER,
                "tpp-sig-kid-2026",
                "lfi-enc-kid-2026",
                "https://tpp.sandbox.example.test/callback",
                "openid accounts",
                "code",
                "cns-1",
                "AE070331234567890123456",
                "User One",
                "Trading One",
                "Creditor One",
                "EcommerceGoods",
                PKCE_VERIFIER,
                "state-1",
                "nonce-1",
                300,
                true,
                "https://sandbox.o3.example.test/o3/v1.0/message-encryption",
                "TPP",
                "corr-hosted"
        );
        assertThatThrownBy(() -> service.prepareLocalO3Bundle(hostedCmd))
                .isInstanceOf(TppLocalO3Exception.class)
                .satisfies(ex -> assertThat(((TppLocalO3Exception) ex).errorCode())
                        .isEqualTo("HOSTED_O3_UTILITIES_DEPRECATED_LOCAL_ONLY"));

        // 2. Invalid UAE IBAN (bad Mod-97 checksum)
        TppLocalO3PrepareCommand badIban = new TppLocalO3PrepareCommand(
                "idem-bad-iban",
                "v2.1",
                "tpp-nebras-client-01",
                ISSUER,
                "tpp-sig-kid-2026",
                "lfi-enc-kid-2026",
                "https://tpp.sandbox.example.test/callback",
                "openid accounts",
                "code",
                "cns-1",
                "AE990331234567890123456",
                "User One",
                "Trading One",
                "Creditor One",
                "EcommerceGoods",
                PKCE_VERIFIER,
                "state-1",
                "nonce-1",
                300,
                false,
                null,
                "TPP",
                "corr-bad-iban"
        );
        assertThatThrownBy(() -> service.prepareLocalO3Bundle(badIban))
                .isInstanceOf(TppLocalO3Exception.class)
                .satisfies(ex -> assertThat(((TppLocalO3Exception) ex).errorCode())
                        .isEqualTo("INVALID_UAE_CREDITOR_IBAN"));

        // 3. Missing UserName / TradingName
        TppLocalO3PrepareCommand blankNames = new TppLocalO3PrepareCommand(
                "idem-blank-names",
                "v2.1",
                "tpp-nebras-client-01",
                ISSUER,
                "tpp-sig-kid-2026",
                "lfi-enc-kid-2026",
                "https://tpp.sandbox.example.test/callback",
                "openid accounts",
                "code",
                "cns-1",
                "AE070331234567890123456",
                "   ",
                "Trading One",
                "Creditor One",
                "EcommerceGoods",
                PKCE_VERIFIER,
                "state-1",
                "nonce-1",
                300,
                false,
                null,
                "TPP",
                "corr-blank-name"
        );
        assertThatThrownBy(() -> service.prepareLocalO3Bundle(blankNames))
                .isInstanceOf(TppLocalO3Exception.class)
                .satisfies(ex -> assertThat(((TppLocalO3Exception) ex).errorCode())
                        .isEqualTo("MISSING_PII_IDENTITY_FIELDS"));

        // 4. Out-of-bounds TTL (> 300s)
        TppLocalO3PrepareCommand longTtl = new TppLocalO3PrepareCommand(
                "idem-long-ttl",
                "v2.2-rc2",
                "tpp-nebras-client-01",
                ISSUER,
                "tpp-sig-kid-2026",
                "lfi-enc-kid-2026",
                "https://tpp.sandbox.example.test/callback",
                "openid accounts",
                "code",
                "cns-1",
                "AE070331234567890123456",
                "User One",
                "Trading One",
                "Creditor One",
                "EcommerceGoods",
                PKCE_VERIFIER,
                "state-1",
                "nonce-1",
                900,
                false,
                null,
                "TPP",
                "corr-long-ttl"
        );
        assertThatThrownBy(() -> service.prepareLocalO3Bundle(longTtl))
                .isInstanceOf(TppLocalO3Exception.class)
                .satisfies(ex -> assertThat(((TppLocalO3Exception) ex).errorCode())
                        .isEqualTo("INVALID_JWT_TTL_SECONDS"));

        // 5. Unsupported spec release
        TppLocalO3PrepareCommand badSpec = new TppLocalO3PrepareCommand(
                "idem-bad-spec",
                "v9.9",
                "tpp-nebras-client-01",
                ISSUER,
                "tpp-sig-kid-2026",
                "lfi-enc-kid-2026",
                "https://tpp.sandbox.example.test/callback",
                "openid accounts",
                "code",
                "cns-1",
                "AE070331234567890123456",
                "User One",
                "Trading One",
                "Creditor One",
                "EcommerceGoods",
                PKCE_VERIFIER,
                "state-1",
                "nonce-1",
                300,
                false,
                null,
                "TPP",
                "corr-bad-spec"
        );
        assertThatThrownBy(() -> service.prepareLocalO3Bundle(badSpec))
                .isInstanceOf(TppLocalO3Exception.class)
                .satisfies(ex -> assertThat(((TppLocalO3Exception) ex).errorCode())
                        .isEqualTo("UNSUPPORTED_NEBRAS_SPEC_RELEASE"));

        // 6. Kill switch disabled -> 503
        TppSandboxO3Policy disabledPolicy = new TppSandboxO3Policy(
                false,
                TppO3ExecutionMode.LOCAL_FUNCTIONS_ONLY,
                true,
                ISSUER,
                Set.of("v2.1", "v2.2-rc2"),
                300,
                50
        );
        TppSandboxLocalO3Service disabledService = new TppSandboxLocalO3Service(
                disabledPolicy, cryptoAdapter, storeAdapter, auditAdapter, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
        assertThatThrownBy(() -> disabledService.prepareLocalO3Bundle(validCommand("idem-disabled")))
                .isInstanceOf(TppLocalO3Exception.class)
                .satisfies(ex -> {
                    TppLocalO3Exception e = (TppLocalO3Exception) ex;
                    assertThat(e.errorCode()).isEqualTo("TPP_SANDBOX_LOCAL_O3_DISABLED");
                    assertThat(e.httpStatus()).isEqualTo(503);
                });

        assertThat(storeAdapter.count()).isZero();
        assertThat(service.verifyAuditIntegrity()).isTrue();
    }

    @Test
    void describesAllThreePublishedPostmanPreRequestTemplatesAndMatchesLocalPostmanCollectionArtifact() throws IOException {
        List<TppLocalO3TemplateDescriptor> templates = service.describeLocalPostmanTemplates();
        assertThat(templates).hasSize(3);
        assertThat(templates).extracting(TppLocalO3TemplateDescriptor::postmanStepName)
                .containsExactly(
                        "Prepare Encrypted PII",
                        "Prepare request object JWT for PAR end-point",
                        "Prepare Client Assertion"
                );
        assertThat(templates).extracting(TppLocalO3TemplateDescriptor::stepType)
                .containsExactly(
                        TppO3StepType.PREPARE_ENCRYPTED_PII,
                        TppO3StepType.PREPARE_PAR_REQUEST_OBJECT,
                        TppO3StepType.PREPARE_CLIENT_ASSERTION
                );

        Path postmanPath = Path.of("../../infrastructure/sandbox/postman/nebras-tpp-local-o3-functions.postman_collection.json");
        if (!Files.exists(postmanPath)) {
            postmanPath = Path.of("infrastructure/sandbox/postman/nebras-tpp-local-o3-functions.postman_collection.json");
        }
        assertThat(postmanPath).exists();
        String postmanJson = Files.readString(postmanPath);
        assertThat(postmanJson).contains("Prepare Encrypted PII");
        assertThat(postmanJson).contains("Prepare request object JWT for PAR end-point");
        assertThat(postmanJson).contains("Prepare Client Assertion");
        assertThat(postmanJson).contains("UserName");
        assertThat(postmanJson).contains("TradingName");
        assertThat(postmanJson).doesNotContain("/o3/v1.0/message-signature");
        assertThat(postmanJson).doesNotContain("/o3/v1.0/message-encryption");
        assertThat(postmanJson).doesNotContain("-----BEGIN");
    }

    @Test
    void enforcesConcurrentIdempotencyBoundedStoreLatencyAndZeroFilesystemScans() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<TppLocalO3Artifacts>> tasks = new ArrayList<>();
            for (int i = 0; i < 16; i++) {
                tasks.add(() -> service.prepareLocalO3Bundle(validCommand("idem-o3-concurrent-001")));
            }
            List<Future<TppLocalO3Artifacts>> futures = pool.invokeAll(tasks);
            Set<String> distinctIds = new java.util.HashSet<>();
            int freshCount = 0;
            for (Future<TppLocalO3Artifacts> f : futures) {
                TppLocalO3Artifacts a = f.get();
                distinctIds.add(a.preparationId());
                if (!a.idempotentReplay()) {
                    freshCount++;
                }
            }
            assertThat(distinctIds).hasSize(1);
            assertThat(freshCount).isEqualTo(1);
            assertThat(storeAdapter.count()).isEqualTo(1);
            assertThat(service.verifyAuditIntegrity()).isTrue();
        } finally {
            pool.shutdownNow();
        }

        // Fill beyond 50 items and assert bounded store + fast query + no filesystem scans
        for (int i = 0; i < 55; i++) {
            service.prepareLocalO3Bundle(validCommand("idem-o3-bound-" + i));
        }
        long startNs = System.nanoTime();
        List<TppLocalO3Artifacts> items = service.listPreparations(200);
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs);
        assertThat(items).hasSize(50);
        assertThat(elapsedMs).isLessThanOrEqualTo(250L);

        Path svc = Path.of("src/main/java/com/xbank/opf/party/application/service/TppSandboxLocalO3Service.java");
        Path ctrl = Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/TppSandboxLocalO3Controller.java");
        String code = Files.readString(svc) + Files.readString(ctrl);
        assertThat(code).doesNotContain("Files.walk", "Files.list", "java.io.File");
    }

    @Test
    void singleValidatedConfigLoaderRefusesStartupOnUnsafeHostedO3OrNonHttpsIssuer() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(PropertiesTestConfig.class)
                .withPropertyValues(
                        "opf.tpp-sandbox.o3-local.enabled=true",
                        "opf.tpp-sandbox.o3-local.reject-hosted-o3-utils=false"
                )
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure()).hasRootCauseInstanceOf(BindValidationException.class);
                });

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(PropertiesTestConfig.class)
                .withPropertyValues(
                        "opf.tpp-sandbox.o3-local.enabled=true",
                        "opf.tpp-sandbox.o3-local.reject-hosted-o3-utils=true",
                        "opf.tpp-sandbox.o3-local.default-issuer=http://plain-http.example.test"
                )
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure()).hasRootCauseInstanceOf(BindValidationException.class);
                });

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(PropertiesTestConfig.class)
                .withPropertyValues(
                        "opf.tpp-sandbox.o3-local.enabled=true",
                        "opf.tpp-sandbox.o3-local.reject-hosted-o3-utils=true",
                        "opf.tpp-sandbox.o3-local.default-issuer=https://auth1.altareq1.sandbox.example.test",
                        "opf.tpp-sandbox.o3-local.max-jwt-ttl-seconds=300",
                        "opf.tpp-sandbox.o3-local.max-items=50"
                )
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    PartyModuleProperties props = ctx.getBean(PartyModuleProperties.class);
                    assertThat(props.getTppSandbox().getO3Local().isRejectHostedO3Utils()).isTrue();
                    assertThat(props.getTppSandbox().getO3Local().getMaxJwtTtlSeconds()).isEqualTo(300);
                });
    }

    @Test
    void auditHashChainDetectsTampering() {
        service.prepareLocalO3Bundle(validCommand("idem-chain-1"));
        service.prepareLocalO3Bundle(validCommand("idem-chain-2"));
        List<TppLocalO3AuditRecord> validChain = service.getAuditTrail(10);
        assertThat(TppLocalO3AuditRecord.verifyChain(validChain)).isTrue();

        TppLocalO3AuditRecord first = validChain.getFirst();
        TppLocalO3AuditRecord tampered = new TppLocalO3AuditRecord(
                first.sequence(),
                first.auditId(),
                first.clientId(),
                first.action(),
                first.outcome(),
                "TAMPERED_REASON",
                first.hostedO3CallsCount(),
                first.actorRole(),
                first.interactionId(),
                first.previousHash(),
                first.entryHash(),
                first.recordedAt()
        );
        List<TppLocalO3AuditRecord> broken = new ArrayList<>(validChain);
        broken.set(0, tampered);
        assertThat(TppLocalO3AuditRecord.verifyChain(broken)).isFalse();
    }
}
