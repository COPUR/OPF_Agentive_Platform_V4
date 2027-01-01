package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.service.TppSandboxLocalO3Service;
import com.xbank.opf.party.domain.model.TppLocalO3Artifacts;
import com.xbank.opf.party.domain.model.TppLocalO3AuditRecord;
import com.xbank.opf.party.domain.model.TppLocalO3Exception;
import com.xbank.opf.party.domain.model.TppLocalO3PrepareCommand;
import com.xbank.opf.party.domain.model.TppLocalO3VerificationCommand;
import com.xbank.opf.party.domain.model.TppLocalO3VerificationResult;
import com.xbank.opf.party.domain.model.TppO3ExecutionMode;
import com.xbank.opf.party.domain.model.TppO3StepType;
import com.xbank.opf.party.domain.model.TppSandboxO3Policy;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryTppLocalO3AuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryTppLocalO3PreparationStoreAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.security.JcaTppLocalO3CryptoAdapter;
import com.xbank.opf.party.infrastructure.config.PartyModuleProperties;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Executable BDD step definitions backing {@code features/backlog/opf_142.feature} (OPF-142).
 */
public class Opf142TppSandboxLocalO3StepDefinitions {

    private static final Instant FIXED_NOW = Instant.parse("2027-01-01T03:00:00Z");
    private static final String PKCE_VERIFIER = "nebras_tpp_local_o3_pkce_verifier_0123456789_abcdefg";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Configuration
    @EnableConfigurationProperties(PartyModuleProperties.class)
    static class LocalO3PropertiesTestConfig {
    }

    private InMemoryTppLocalO3PreparationStoreAdapter storeAdapter;
    private InMemoryTppLocalO3AuditAdapter auditAdapter;
    private JcaTppLocalO3CryptoAdapter cryptoAdapter;
    private TppSandboxLocalO3Service localO3Service;
    private String activeSpecRelease;
    private String activeIssuer;
    private String activeCreditorIban;
    private String activeUserName;
    private String activeTradingName;
    private String activeClientId;
    private TppLocalO3Artifacts preparedArtifacts;
    private TppLocalO3Artifacts replayedArtifacts;
    private TppLocalO3VerificationResult verificationResult;
    private TppLocalO3Exception lastException;
    private int auditCountAfterFirstPrepare;
    private Throwable startupFailure;
    private List<TppLocalO3Artifacts> boundedQueryResults;
    private long boundedQueryLatencyMs;

    private void initService(String specRelease, String issuer, int maxItems) {
        activeSpecRelease = specRelease;
        activeIssuer = issuer;
        activeCreditorIban = "AE070331234567890123456";
        activeUserName = "Al Tariq Treasury Ops";
        activeTradingName = "Al Tariq Retail LLC";
        activeClientId = "tpp-nebras-sandbox-01";
        storeAdapter = new InMemoryTppLocalO3PreparationStoreAdapter(maxItems);
        auditAdapter = new InMemoryTppLocalO3AuditAdapter();
        cryptoAdapter = new JcaTppLocalO3CryptoAdapter();
        TppSandboxO3Policy policy = new TppSandboxO3Policy(
                true,
                TppO3ExecutionMode.LOCAL_FUNCTIONS_ONLY,
                true,
                issuer,
                Set.of("v2.1", "v2.2-rc2", "v2.2"),
                300,
                maxItems
        );
        localO3Service = new TppSandboxLocalO3Service(
                policy,
                cryptoAdapter,
                storeAdapter,
                auditAdapter,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
        preparedArtifacts = null;
        replayedArtifacts = null;
        verificationResult = null;
        lastException = null;
        boundedQueryResults = null;
    }

    private TppLocalO3PrepareCommand buildCommand(
            String idempotencyKey,
            String clientId,
            String signingKid,
            String consentId,
            String creditorIban,
            String userName,
            String tradingName,
            boolean useHostedO3Utils,
            String hostedO3Endpoint
    ) {
        return new TppLocalO3PrepareCommand(
                idempotencyKey,
                activeSpecRelease,
                clientId,
                activeIssuer,
                signingKid,
                "lfi-enc-kid-2026",
                "https://tpp.sandbox.example.test/oauth/callback",
                "openid accounts payments",
                "v2.1".equals(activeSpecRelease) ? "code id_token" : "code",
                consentId,
                creditorIban,
                userName,
                tradingName,
                "Al Tariq Merchant Settlement",
                "EcommerceGoods",
                PKCE_VERIFIER,
                "state-nebras-001",
                "nonce-nebras-001",
                300,
                useHostedO3Utils,
                hostedO3Endpoint,
                "TPP",
                "corr-opf142-" + idempotencyKey
        );
    }

    @Given("the OPF TPP sandbox local O3 toolkit configured for Nebras spec release {string} with issuer {string}")
    public void givenLocalO3ToolkitConfigured(String specRelease, String issuer) {
        initService(specRelease, issuer, 50);
    }

    @When("the TPP prepares local Encrypted PII for creditor IBAN {string}, user name {string} and trading name {string}")
    public void whenTppPreparesLocalEncryptedPii(String iban, String userName, String tradingName) {
        activeCreditorIban = iban;
        activeUserName = userName;
        activeTradingName = tradingName;
        preparedArtifacts = localO3Service.prepareLocalO3Bundle(buildCommand(
                "idem-bdd-pii-001",
                activeClientId,
                "tpp-sig-kid-2026",
                "cns-uae-pii-001",
                iban,
                userName,
                tradingName,
                false,
                null
        ));
        verificationResult = localO3Service.verifyLocalO3Bundle(new TppLocalO3VerificationCommand(
                activeClientId,
                activeIssuer,
                iban,
                userName,
                tradingName,
                preparedArtifacts.encryptedPiiJwe(),
                preparedArtifacts.parRequestObjectJwt(),
                preparedArtifacts.clientAssertionJwt(),
                "TPP",
                "corr-verify-pii-001"
        ));
    }

    @Then("a 5-part RSA-OAEP-256 A256GCM compact JWE wrapping a PS256 signed JWT is produced locally with zero hosted O3 calls and verifies cleanly")
    public void thenFivePartJweWrappingPs256JwtVerifiesCleanly() throws Exception {
        assertNotNull(preparedArtifacts);
        assertEquals(0, preparedArtifacts.hostedO3CallsCount());
        assertEquals(TppO3ExecutionMode.LOCAL_FUNCTIONS_ONLY, preparedArtifacts.executionMode());
        String[] jweParts = preparedArtifacts.encryptedPiiJwe().split("\\.", -1);
        assertEquals(5, jweParts.length);
        JsonNode jweHeader = JSON.readTree(new String(Base64.getUrlDecoder().decode(jweParts[0]), StandardCharsets.UTF_8));
        assertEquals("RSA-OAEP-256", jweHeader.path("alg").asText());
        assertEquals("A256GCM", jweHeader.path("enc").asText());
        assertEquals("JWT", jweHeader.path("cty").asText());
        assertNotNull(verificationResult);
        assertTrue(verificationResult.allValid());
        assertTrue(verificationResult.encryptedPiiValid());
        assertTrue(verificationResult.creditorIbanValid());
        assertTrue(verificationResult.userAndTradingNameValid());
        assertEquals(0, verificationResult.hostedO3CallsCount());
    }

    @When("the TPP prepares a local PAR Request Object JWT for client {string} with consent {string} and creditor IBAN {string}")
    public void whenTppPreparesLocalParRequestObject(String clientId, String consentId, String iban) {
        activeClientId = clientId;
        activeCreditorIban = iban;
        preparedArtifacts = localO3Service.prepareLocalO3Bundle(buildCommand(
                "idem-bdd-par-001",
                clientId,
                "tpp-sig-kid-2026",
                consentId,
                iban,
                activeUserName,
                activeTradingName,
                false,
                null
        ));
        verificationResult = localO3Service.verifyLocalO3Bundle(new TppLocalO3VerificationCommand(
                clientId,
                activeIssuer,
                iban,
                activeUserName,
                activeTradingName,
                preparedArtifacts.encryptedPiiJwe(),
                preparedArtifacts.parRequestObjectJwt(),
                preparedArtifacts.clientAssertionJwt(),
                "TPP",
                "corr-verify-par-001"
        ));
    }

    @Then("the PS256 Request Object JWT contains aud equal to issuer, valid iat, nbf and exp bounds, PKCE S256 challenge and embedded encrypted PII with zero hosted O3 calls")
    public void thenParRequestObjectJwtMatchesNebrasTemplate() throws Exception {
        assertNotNull(preparedArtifacts);
        assertEquals(0, preparedArtifacts.hostedO3CallsCount());
        String[] parts = preparedArtifacts.parRequestObjectJwt().split("\\.");
        assertEquals(3, parts.length);
        JsonNode header = JSON.readTree(new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8));
        JsonNode claims = JSON.readTree(new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8));
        assertEquals("PS256", header.path("alg").asText());
        assertEquals(activeIssuer, claims.path("aud").asText());
        assertEquals(activeClientId, claims.path("iss").asText());
        assertEquals(activeClientId, claims.path("client_id").asText());
        assertEquals("S256", claims.path("code_challenge_method").asText());
        assertEquals(preparedArtifacts.pkceCodeChallenge(), claims.path("code_challenge").asText());
        long iat = claims.path("iat").asLong();
        long nbf = claims.path("nbf").asLong();
        long exp = claims.path("exp").asLong();
        assertTrue(nbf <= iat && exp > iat && (exp - iat) <= 300);
        String embeddedPii = claims.path("authorization_details").get(0)
                .path("consent").path("PersonalIdentifiableInformation").asText();
        assertEquals(preparedArtifacts.encryptedPiiJwe(), embeddedPii);
        assertTrue(verificationResult.parRequestObjectValid());
        assertTrue(verificationResult.audMatchesIssuer());
        assertTrue(verificationResult.timeClaimsValid());
    }

    @When("the TPP prepares a local private_key_jwt Client Assertion for client {string} with signing kid {string}")
    public void whenTppPreparesLocalClientAssertion(String clientId, String signingKid) {
        activeClientId = clientId;
        preparedArtifacts = localO3Service.prepareLocalO3Bundle(buildCommand(
                "idem-bdd-assertion-001",
                clientId,
                signingKid,
                "cns-uae-assertion-001",
                activeCreditorIban,
                activeUserName,
                activeTradingName,
                false,
                null
        ));
        verificationResult = localO3Service.verifyLocalO3Bundle(new TppLocalO3VerificationCommand(
                clientId,
                activeIssuer,
                activeCreditorIban,
                activeUserName,
                activeTradingName,
                preparedArtifacts.encryptedPiiJwe(),
                preparedArtifacts.parRequestObjectJwt(),
                preparedArtifacts.clientAssertionJwt(),
                "TPP",
                "corr-verify-assertion-001"
        ));
    }

    @Then("the PS256 Client Assertion JWT binds iss and sub to {string}, sets aud to issuer, and verifies with bounded expiry")
    public void thenClientAssertionJwtBindsIssSubAudAndVerifies(String expectedClientId) throws Exception {
        assertNotNull(preparedArtifacts);
        String[] parts = preparedArtifacts.clientAssertionJwt().split("\\.");
        assertEquals(3, parts.length);
        JsonNode header = JSON.readTree(new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8));
        JsonNode claims = JSON.readTree(new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8));
        assertEquals("PS256", header.path("alg").asText());
        assertEquals("tpp-sig-kid-2026", header.path("kid").asText());
        assertEquals(expectedClientId, claims.path("iss").asText());
        assertEquals(expectedClientId, claims.path("sub").asText());
        assertEquals(activeIssuer, claims.path("aud").asText());
        assertFalse(claims.path("jti").asText().isBlank());
        assertTrue(claims.path("exp").asLong() - claims.path("iat").asLong() <= 300);
        assertTrue(verificationResult.clientAssertionValid());
        assertTrue(verificationResult.allValid());
    }

    @When("the TPP executes the complete local O3 preparation bundle with idempotency key {string}")
    public void whenTppExecutesCompleteLocalO3Bundle(String idempotencyKey) {
        preparedArtifacts = localO3Service.prepareLocalO3Bundle(buildCommand(
                idempotencyKey,
                activeClientId,
                "tpp-sig-kid-2026",
                "cns-uae-bundle-001",
                activeCreditorIban,
                activeUserName,
                activeTradingName,
                false,
                null
        ));
    }

    @Then("steps {string}, {string} and {string} complete locally with zero hosted O3 calls and a verified SHA-256 audit entry")
    public void thenAllThreeStepsCompleteLocallyWithAudit(String step1, String step2, String step3) {
        assertNotNull(preparedArtifacts);
        assertEquals(
                List.of(TppO3StepType.valueOf(step1), TppO3StepType.valueOf(step2), TppO3StepType.valueOf(step3)),
                preparedArtifacts.executedSteps()
        );
        assertEquals(0, preparedArtifacts.hostedO3CallsCount());
        assertEquals(64, preparedArtifacts.auditHash().length());
        assertTrue(localO3Service.verifyAuditIntegrity());
        List<TppLocalO3AuditRecord> audit = localO3Service.getAuditTrail(10);
        assertEquals(1, audit.size());
        assertEquals(0, audit.getFirst().hostedO3CallsCount());
    }

    @When("a TPP request attempts to route signing or encryption through deprecated hosted O3 utility endpoint {string}")
    public void whenTppAttemptsHostedO3UtilityEndpoint(String hostedEndpoint) {
        try {
            localO3Service.prepareLocalO3Bundle(buildCommand(
                    "idem-bdd-hosted-block",
                    activeClientId,
                    "tpp-sig-kid-2026",
                    "cns-uae-hosted-001",
                    activeCreditorIban,
                    activeUserName,
                    activeTradingName,
                    true,
                    hostedEndpoint
            ));
        } catch (TppLocalO3Exception ex) {
            lastException = ex;
        }
    }

    @Then("it is rejected fail-closed with {string} and zero preparation state is persisted")
    public void thenRejectedFailClosedWithZeroPreparationState(String expectedErrorCode) {
        assertNotNull(lastException);
        assertEquals(expectedErrorCode, lastException.errorCode());
        assertEquals(400, lastException.httpStatus());
        assertTrue(storeAdapter.findAll(50).isEmpty());
        assertTrue(localO3Service.verifyAuditIntegrity());
        assertEquals(TppLocalO3AuditRecord.Outcome.BLOCKED, localO3Service.getAuditTrail(10).getFirst().outcome());
    }

    @When("a TPP local O3 preparation request submits invalid UAE creditor IBAN {string} with blank trading name")
    public void whenTppSubmitsInvalidCreditorIban(String invalidIban) {
        try {
            localO3Service.prepareLocalO3Bundle(buildCommand(
                    "idem-bdd-invalid-iban",
                    activeClientId,
                    "tpp-sig-kid-2026",
                    "cns-uae-invalid-001",
                    invalidIban,
                    activeUserName,
                    "   ",
                    false,
                    null
            ));
        } catch (TppLocalO3Exception ex) {
            lastException = ex;
        }
    }

    @Given("a TPP local O3 bundle was already prepared with idempotency key {string}")
    public void givenBundleAlreadyPreparedWithIdempotencyKey(String idempotencyKey) {
        initService("v2.2-rc2", "https://auth1.altareq1.sandbox.example.test", 50);
        preparedArtifacts = localO3Service.prepareLocalO3Bundle(buildCommand(
                idempotencyKey,
                activeClientId,
                "tpp-sig-kid-2026",
                "cns-uae-replay-001",
                activeCreditorIban,
                activeUserName,
                activeTradingName,
                false,
                null
        ));
        auditCountAfterFirstPrepare = localO3Service.getAuditTrail(50).size();
    }

    @When("the identical TPP local O3 preparation request is replayed with {string}")
    public void whenIdenticalPreparationRequestReplayed(String idempotencyKey) {
        replayedArtifacts = localO3Service.prepareLocalO3Bundle(buildCommand(
                idempotencyKey,
                activeClientId,
                "tpp-sig-kid-2026",
                "cns-uae-replay-001",
                activeCreditorIban,
                activeUserName,
                activeTradingName,
                false,
                null
        ));
    }

    @Then("the original local O3 artifacts are returned marked as an idempotent replay with zero duplicate preparation records or audit entries")
    public void thenOriginalArtifactsReturnedAsIdempotentReplay() {
        assertNotNull(preparedArtifacts);
        assertNotNull(replayedArtifacts);
        assertFalse(preparedArtifacts.idempotentReplay());
        assertTrue(replayedArtifacts.idempotentReplay());
        assertEquals(preparedArtifacts.preparationId(), replayedArtifacts.preparationId());
        assertEquals(preparedArtifacts.encryptedPiiJwe(), replayedArtifacts.encryptedPiiJwe());
        assertEquals(1, storeAdapter.count());
        assertEquals(auditCountAfterFirstPrepare, localO3Service.getAuditTrail(50).size());
    }

    @Given("per-environment TPP sandbox local O3 configuration")
    public void givenPerEnvironmentTppSandboxConfig() {
        startupFailure = null;
    }

    @When("hosted O3 utility rejection is disabled or default issuer uses insecure HTTP")
    public void whenHostedO3RejectionDisabledOrHttpIssuer() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(LocalO3PropertiesTestConfig.class)
                .withPropertyValues(
                        "opf.tpp-sandbox.o3-local.enabled=true",
                        "opf.tpp-sandbox.o3-local.reject-hosted-o3-utils=false",
                        "opf.tpp-sandbox.o3-local.default-issuer=http://insecure.example.test"
                )
                .run(ctx -> startupFailure = ctx.getStartupFailure());
    }

    @Then("the single validated TPP sandbox config loader refuses to start with a validation failure")
    public void thenSingleValidatedTppSandboxConfigRefusesToStart() {
        assertNotNull(startupFailure, "Expected BindValidationException when hosted O3 rejection is disabled");
        Throwable root = startupFailure;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        assertInstanceOf(BindValidationException.class, root);
    }

    @Given("the OPF TPP sandbox local O3 toolkit configured with max items cap {int}")
    public void givenLocalO3ToolkitWithMaxItemsCap(int maxItems) {
        initService("v2.2-rc2", "https://auth1.altareq1.sandbox.example.test", maxItems);
    }

    @When("{int} unique local O3 bundle preparations are submitted and recent history is queried")
    public void whenUniquePreparationsSubmittedAndHistoryQueried(int count) {
        for (int i = 0; i < count; i++) {
            localO3Service.prepareLocalO3Bundle(buildCommand(
                    "idem-io-budget-" + i,
                    activeClientId,
                    "tpp-sig-kid-2026",
                    "cns-io-" + i,
                    activeCreditorIban,
                    activeUserName,
                    activeTradingName,
                    false,
                    null
            ));
        }
        long startNs = System.nanoTime();
        boundedQueryResults = localO3Service.listPreparations(500);
        boundedQueryLatencyMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs);
    }

    @Then("stored queries remain bounded at {int} items within the {int} ms latency budget with constant-time idempotency lookup and zero filesystem scans")
    public void thenQueriesRemainBoundedWithinLatencyBudgetAndZeroFsScans(int maxItems, int maxLatencyMs) throws IOException {
        assertNotNull(boundedQueryResults);
        assertEquals(maxItems, boundedQueryResults.size());
        assertTrue(boundedQueryLatencyMs <= maxLatencyMs,
                "Expected query latency <= " + maxLatencyMs + "ms, got " + boundedQueryLatencyMs + "ms");
        Path servicePath = Path.of("src/main/java/com/xbank/opf/party/application/service/TppSandboxLocalO3Service.java");
        Path controllerPath = Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/TppSandboxLocalO3Controller.java");
        String combined = Files.readString(servicePath) + Files.readString(controllerPath);
        assertFalse(combined.contains("Files.walk"));
        assertFalse(combined.contains("Files.list"));
        assertFalse(combined.contains("java.io.File"));
    }
}
