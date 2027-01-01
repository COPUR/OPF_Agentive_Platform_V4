package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.ManageTppSandboxLocalO3UseCase;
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
import com.xbank.opf.party.domain.port.out.TppLocalO3AuditPort;
import com.xbank.opf.party.domain.port.out.TppLocalO3CryptoPort;
import com.xbank.opf.party.domain.port.out.TppLocalO3PreparationStorePort;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Pure Java 25 application service executing Nebras TPP sandbox local O3 functions
 * (Encrypted PII, PAR Request Object JWT, private_key_jwt Client Assertion) with zero hosted O3 calls (OPF-142).
 */
public final class TppSandboxLocalO3Service implements ManageTppSandboxLocalO3UseCase {

    private static final Set<String> ALLOWED_RESPONSE_TYPES = Set.of("code", "code id_token");
    private static final List<TppO3StepType> ORDERED_LOCAL_STEPS = List.of(
            TppO3StepType.PREPARE_ENCRYPTED_PII,
            TppO3StepType.PREPARE_PAR_REQUEST_OBJECT,
            TppO3StepType.PREPARE_CLIENT_ASSERTION
    );

    private final TppSandboxO3Policy policy;
    private final TppLocalO3CryptoPort cryptoPort;
    private final TppLocalO3PreparationStorePort storePort;
    private final TppLocalO3AuditPort auditPort;
    private final Clock clock;
    private final Object commandLock = new Object();

    public TppSandboxLocalO3Service(
            TppSandboxO3Policy policy,
            TppLocalO3CryptoPort cryptoPort,
            TppLocalO3PreparationStorePort storePort,
            TppLocalO3AuditPort auditPort,
            Clock clock
    ) {
        this.policy = Objects.requireNonNull(policy, "policy must not be null");
        this.cryptoPort = Objects.requireNonNull(cryptoPort, "cryptoPort must not be null");
        this.storePort = Objects.requireNonNull(storePort, "storePort must not be null");
        this.auditPort = Objects.requireNonNull(auditPort, "auditPort must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public TppSandboxO3Policy policy() {
        return policy;
    }

    @Override
    public TppLocalO3Artifacts prepareLocalO3Bundle(TppLocalO3PrepareCommand command) {
        Objects.requireNonNull(command, "command must not be null");
        Instant now = Instant.now(clock);
        String clientId = trim(command.clientId());
        String actor = normalizeActor(command.actorRole());
        String interactionId = normalizeInteraction(command.interactionId());

        if (!policy.enabled()) {
            throw reject(clientId, "PREPARE_LOCAL_O3_BUNDLE", "TPP_SANDBOX_LOCAL_O3_DISABLED", 503,
                    "TPP sandbox local O3 tooling is disabled via kill switch", actor, interactionId, now);
        }

        if (policy.rejectHostedO3Utils()
                && (command.useHostedO3Utils()
                || TppSandboxO3Policy.isDeprecatedHostedO3Reference(command.hostedO3EndpointOverride())
                || TppSandboxO3Policy.isDeprecatedHostedO3Reference(command.issuer()))) {
            throw reject(clientId, "PREPARE_LOCAL_O3_BUNDLE", "HOSTED_O3_UTILITIES_DEPRECATED_LOCAL_ONLY", 400,
                    "Hosted O3 Utility endpoints were replaced by local pre-request functions on 28 Dec 2026; local execution only",
                    actor, interactionId, now);
        }

        String idempotencyKey = trim(command.idempotencyKey());
        if (idempotencyKey.isEmpty()) {
            throw reject(clientId, "PREPARE_LOCAL_O3_BUNDLE", "MISSING_IDEMPOTENCY_KEY", 400,
                    "Idempotency-Key header is required", actor, interactionId, now);
        }

        String specRelease = trim(command.specRelease());
        if (specRelease.isEmpty() || !policy.supportedSpecReleases().contains(specRelease)) {
            throw reject(clientId, "PREPARE_LOCAL_O3_BUNDLE", "UNSUPPORTED_NEBRAS_SPEC_RELEASE", 400,
                    "specRelease must be one of " + policy.supportedSpecReleases(), actor, interactionId, now);
        }

        if (clientId.isEmpty()) {
            throw reject("unknown-client", "PREPARE_LOCAL_O3_BUNDLE", "MISSING_CLIENT_ID", 400,
                    "clientId is required", actor, interactionId, now);
        }

        String issuer = trim(command.issuer()).isEmpty() ? policy.defaultIssuer() : trim(command.issuer());
        if (!TppSandboxO3Policy.isHttpsUri(issuer)) {
            throw reject(clientId, "PREPARE_LOCAL_O3_BUNDLE", "INVALID_ISSUER_URI", 400,
                    "issuer must be a valid HTTPS URI (used as aud = issuer)", actor, interactionId, now);
        }

        String signingKid = trim(command.signingKid());
        String lfiEncryptionKid = trim(command.lfiEncryptionKid());
        if (signingKid.isEmpty() || lfiEncryptionKid.isEmpty()) {
            throw reject(clientId, "PREPARE_LOCAL_O3_BUNDLE", "MISSING_SIGNING_OR_ENCRYPTION_KID", 400,
                    "signingKid and lfiEncryptionKid are required", actor, interactionId, now);
        }

        String redirectUri = trim(command.redirectUri());
        if (!TppSandboxO3Policy.isHttpsUri(redirectUri)) {
            throw reject(clientId, "PREPARE_LOCAL_O3_BUNDLE", "INVALID_REDIRECT_URI", 400,
                    "redirectUri must be a valid HTTPS URI", actor, interactionId, now);
        }

        String scope = trim(command.scope());
        if (scope.isEmpty() || !scope.contains("openid")) {
            throw reject(clientId, "PREPARE_LOCAL_O3_BUNDLE", "INVALID_OPENID_SCOPE", 400,
                    "scope must be non-blank and include openid", actor, interactionId, now);
        }

        String responseType = trim(command.responseType()).isEmpty() ? "code" : trim(command.responseType());
        if (!ALLOWED_RESPONSE_TYPES.contains(responseType)) {
            throw reject(clientId, "PREPARE_LOCAL_O3_BUNDLE", "INVALID_RESPONSE_TYPE", 400,
                    "responseType must be 'code' or 'code id_token'", actor, interactionId, now);
        }

        String consentId = trim(command.consentId());
        if (consentId.isEmpty()) {
            throw reject(clientId, "PREPARE_LOCAL_O3_BUNDLE", "MISSING_CONSENT_ID", 400,
                    "consentId is required for PAR authorization_details", actor, interactionId, now);
        }

        String normalizedIban = TppSandboxO3Policy.normalizeIban(command.creditorIban());
        if (!TppSandboxO3Policy.isValidUaeIban(normalizedIban)) {
            throw reject(clientId, "PREPARE_LOCAL_O3_BUNDLE", "INVALID_UAE_CREDITOR_IBAN", 400,
                    "creditorIban must be a valid 23-character ISO 13616 Mod-97 UAE IBAN", actor, interactionId, now);
        }

        String userName = trim(command.userName());
        String tradingName = trim(command.tradingName());
        if (userName.isEmpty() || tradingName.isEmpty()) {
            throw reject(clientId, "PREPARE_LOCAL_O3_BUNDLE", "MISSING_PII_IDENTITY_FIELDS", 400,
                    "UserName and TradingName are required for Nebras Encrypted PII", actor, interactionId, now);
        }

        String creditorName = trim(command.creditorName()).isEmpty() ? tradingName : trim(command.creditorName());
        String paymentContextCode = trim(command.paymentContextCode()).isEmpty()
                ? "EcommerceGoods"
                : trim(command.paymentContextCode());

        String pkceVerifier = trim(command.pkceCodeVerifier());
        if (pkceVerifier.length() < 43 || pkceVerifier.length() > 128) {
            throw reject(clientId, "PREPARE_LOCAL_O3_BUNDLE", "INVALID_PKCE_CODE_VERIFIER", 400,
                    "RFC 7636 pkceCodeVerifier must be 43..128 characters", actor, interactionId, now);
        }

        String state = trim(command.state());
        String nonce = trim(command.nonce());
        if (state.isEmpty() || nonce.isEmpty()) {
            throw reject(clientId, "PREPARE_LOCAL_O3_BUNDLE", "MISSING_STATE_OR_NONCE", 400,
                    "state and nonce are required", actor, interactionId, now);
        }

        int ttlSeconds = command.ttlSeconds();
        if (ttlSeconds < 30 || ttlSeconds > policy.maxJwtTtlSeconds()) {
            throw reject(clientId, "PREPARE_LOCAL_O3_BUNDLE", "INVALID_JWT_TTL_SECONDS", 400,
                    "ttlSeconds must be between 30 and " + policy.maxJwtTtlSeconds(), actor, interactionId, now);
        }

        TppLocalO3PrepareCommand normalizedCmd = new TppLocalO3PrepareCommand(
                idempotencyKey,
                specRelease,
                clientId,
                issuer,
                signingKid,
                lfiEncryptionKid,
                redirectUri,
                scope,
                responseType,
                consentId,
                normalizedIban,
                userName,
                tradingName,
                creditorName,
                paymentContextCode,
                pkceVerifier,
                state,
                nonce,
                ttlSeconds,
                false,
                null,
                actor,
                interactionId
        );
        String fingerprint = computePayloadFingerprint(normalizedCmd);

        synchronized (commandLock) {
            Optional<TppLocalO3Artifacts> existing = storePort.findByIdempotencyKey(idempotencyKey);
            if (existing.isPresent()) {
                TppLocalO3Artifacts prev = existing.get();
                if (!prev.payloadFingerprint().equals(fingerprint)) {
                    throw reject(clientId, "PREPARE_LOCAL_O3_BUNDLE", "IDEMPOTENCY_KEY_PAYLOAD_CONFLICT", 409,
                            "Idempotency-Key already used with a different TPP local O3 payload",
                            actor, interactionId, now);
                }
                return prev.asReplay();
            }

            TppLocalO3CryptoPort.PreparedCryptoBundle bundle = cryptoPort.prepareAllLocalArtifacts(normalizedCmd, now);
            TppLocalO3AuditRecord audit = auditPort.append(
                    clientId,
                    "PREPARE_LOCAL_O3_BUNDLE",
                    TppLocalO3AuditRecord.Outcome.ACCEPTED,
                    "LOCAL_O3_FUNCTIONS_EXECUTED_ZERO_HOSTED_CALLS",
                    0,
                    actor,
                    interactionId,
                    now
            );

            TppLocalO3Artifacts artifacts = new TppLocalO3Artifacts(
                    "o3loc-" + UUID.randomUUID(),
                    idempotencyKey,
                    fingerprint,
                    specRelease,
                    TppO3ExecutionMode.LOCAL_FUNCTIONS_ONLY,
                    0,
                    clientId,
                    issuer,
                    signingKid,
                    lfiEncryptionKid,
                    consentId,
                    bundle.pkceCodeChallenge(),
                    bundle.encryptedPiiJwe(),
                    bundle.parRequestObjectJwt(),
                    bundle.clientAssertionJwt(),
                    ORDERED_LOCAL_STEPS,
                    false,
                    audit.entryHash(),
                    now
            );
            return storePort.save(artifacts);
        }
    }

    @Override
    public TppLocalO3VerificationResult verifyLocalO3Bundle(TppLocalO3VerificationCommand command) {
        Objects.requireNonNull(command, "command must not be null");
        Instant now = Instant.now(clock);
        String clientId = trim(command.expectedClientId());
        String actor = normalizeActor(command.actorRole());
        String interactionId = normalizeInteraction(command.interactionId());

        if (!policy.enabled()) {
            throw reject(clientId, "VERIFY_LOCAL_O3_BUNDLE", "TPP_SANDBOX_LOCAL_O3_DISABLED", 503,
                    "TPP sandbox local O3 tooling is disabled via kill switch", actor, interactionId, now);
        }

        TppLocalO3CryptoPort.CryptoVerificationOutcome outcome = cryptoPort.verifyAllLocalArtifacts(command, now);
        boolean valid = outcome.allValid();
        TppLocalO3AuditRecord audit = auditPort.append(
                clientId.isEmpty() ? "unknown-client" : clientId,
                "VERIFY_LOCAL_O3_BUNDLE",
                valid ? TppLocalO3AuditRecord.Outcome.ACCEPTED : TppLocalO3AuditRecord.Outcome.BLOCKED,
                valid ? "LOCAL_O3_ARTIFACTS_VERIFIED" : outcome.failureReason(),
                0,
                actor,
                interactionId,
                now
        );

        return new TppLocalO3VerificationResult(
                "o3ver-" + UUID.randomUUID(),
                valid,
                outcome.encryptedPiiValid(),
                outcome.parRequestObjectValid(),
                outcome.clientAssertionValid(),
                outcome.audMatchesIssuer(),
                outcome.timeClaimsValid(),
                outcome.creditorIbanValid(),
                outcome.userAndTradingNameValid(),
                0,
                valid ? null : outcome.failureReason(),
                audit.entryHash(),
                now
        );
    }

    @Override
    public List<TppLocalO3Artifacts> listPreparations(int limit) {
        return storePort.findAll(clampLimit(limit));
    }

    @Override
    public List<TppLocalO3AuditRecord> getAuditTrail(int limit) {
        return auditPort.findRecent(clampLimit(limit));
    }

    @Override
    public boolean verifyAuditIntegrity() {
        return auditPort.verifyIntegrity();
    }

    @Override
    public String currentAuditHeadHash() {
        return auditPort.currentHeadHash();
    }

    @Override
    public List<TppLocalO3TemplateDescriptor> describeLocalPostmanTemplates() {
        Map<String, Object> piiTemplate = new LinkedHashMap<>();
        piiTemplate.put("iss", "{{client_id}}");
        piiTemplate.put("aud", "{{issuer}}");
        piiTemplate.put("iat", "{{epoch_now}}");
        piiTemplate.put("nbf", "{{epoch_now}}");
        piiTemplate.put("exp", "{{epoch_now_plus_300}}");
        piiTemplate.put("jti", "{{uuid_v4}}");
        piiTemplate.put("Initiation", Map.of(
                "CreditorAccount", Map.of(
                        "SchemeName", "IBAN",
                        "Identification", "{{creditor_iban}}",
                        "Name", "{{creditor_name}}"
                ),
                "UserName", "{{user_name}}",
                "TradingName", "{{trading_name}}"
        ));
        piiTemplate.put("Risk", Map.of("PaymentContextCode", "{{payment_context_code}}"));

        Map<String, Object> parTemplate = new LinkedHashMap<>();
        parTemplate.put("iss", "{{client_id}}");
        parTemplate.put("aud", "{{issuer}}");
        parTemplate.put("client_id", "{{client_id}}");
        parTemplate.put("response_type", "code");
        parTemplate.put("response_mode", "jwt");
        parTemplate.put("redirect_uri", "{{redirect_uri}}");
        parTemplate.put("scope", "openid accounts payments");
        parTemplate.put("state", "{{state}}");
        parTemplate.put("nonce", "{{nonce}}");
        parTemplate.put("code_challenge", "{{pkce_s256_challenge}}");
        parTemplate.put("code_challenge_method", "S256");
        parTemplate.put("iat", "{{epoch_now}}");
        parTemplate.put("nbf", "{{epoch_now}}");
        parTemplate.put("exp", "{{epoch_now_plus_300}}");
        parTemplate.put("jti", "{{uuid_v4}}");
        parTemplate.put("authorization_details", List.of(Map.of(
                "type", "urn:openfinanceuae:service-initiation-consent:v1.2",
                "consent", Map.of(
                        "ConsentId", "{{consent_id}}",
                        "PersonalIdentifiableInformation", "{{encrypted_pii_jwe}}"
                )
        )));

        Map<String, Object> assertionTemplate = new LinkedHashMap<>();
        assertionTemplate.put("iss", "{{client_id}}");
        assertionTemplate.put("sub", "{{client_id}}");
        assertionTemplate.put("aud", "{{issuer}}");
        assertionTemplate.put("iat", "{{epoch_now}}");
        assertionTemplate.put("nbf", "{{epoch_now}}");
        assertionTemplate.put("exp", "{{epoch_now_plus_300}}");
        assertionTemplate.put("jti", "{{uuid_v4}}");

        return List.of(
                new TppLocalO3TemplateDescriptor(
                        TppO3StepType.PREPARE_ENCRYPTED_PII,
                        "Prepare Encrypted PII",
                        "Nested JWS(PS256) inside JWE(RSA-OAEP-256 + A256GCM)",
                        List.of("iss", "aud=issuer", "iat", "nbf", "exp", "jti", "IBAN creditor", "UserName", "TradingName"),
                        piiTemplate
                ),
                new TppLocalO3TemplateDescriptor(
                        TppO3StepType.PREPARE_PAR_REQUEST_OBJECT,
                        "Prepare request object JWT for PAR end-point",
                        "JWS(PS256, typ=oauth-authz-req+jwt)",
                        List.of("iss", "aud=issuer", "client_id", "iat", "nbf", "exp", "jti", "code_challenge(S256)", "authorization_details.PersonalIdentifiableInformation"),
                        parTemplate
                ),
                new TppLocalO3TemplateDescriptor(
                        TppO3StepType.PREPARE_CLIENT_ASSERTION,
                        "Prepare Client Assertion",
                        "private_key_jwt JWS(PS256, typ=JWT)",
                        List.of("iss=client_id", "sub=client_id", "aud=issuer", "iat", "nbf", "exp", "jti", "kid"),
                        assertionTemplate
                )
        );
    }

    private int clampLimit(int requested) {
        if (requested < 1) {
            return 1;
        }
        return Math.min(requested, policy.maxItems());
    }

    private static String computePayloadFingerprint(TppLocalO3PrepareCommand cmd) {
        String canonical = String.join("|",
                cmd.specRelease(),
                cmd.clientId(),
                cmd.issuer(),
                cmd.signingKid(),
                cmd.lfiEncryptionKid(),
                cmd.redirectUri(),
                cmd.scope(),
                cmd.responseType(),
                cmd.consentId(),
                cmd.creditorIban(),
                cmd.userName(),
                cmd.tradingName(),
                cmd.creditorName(),
                cmd.paymentContextCode(),
                TppLocalO3AuditRecord.sha256Hex(cmd.pkceCodeVerifier()),
                cmd.state(),
                cmd.nonce(),
                Integer.toString(cmd.ttlSeconds())
        );
        return TppLocalO3AuditRecord.sha256Hex(canonical);
    }

    private TppLocalO3Exception reject(
            String clientId,
            String action,
            String errorCode,
            int httpStatus,
            String message,
            String actor,
            String interactionId,
            Instant now
    ) {
        TppLocalO3AuditRecord audit = auditPort.append(
                clientId == null || clientId.isBlank() ? "unknown-client" : clientId,
                action,
                TppLocalO3AuditRecord.Outcome.BLOCKED,
                errorCode,
                0,
                actor,
                interactionId,
                now
        );
        return new TppLocalO3Exception(
                errorCode,
                httpStatus,
                message,
                audit.auditId(),
                audit.sequence(),
                audit.entryHash()
        );
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private static String normalizeActor(String actor) {
        return actor == null || actor.isBlank() ? "TPP" : actor.trim();
    }

    private static String normalizeInteraction(String interactionId) {
        return interactionId == null || interactionId.isBlank()
                ? UUID.randomUUID().toString()
                : interactionId.trim();
    }
}
