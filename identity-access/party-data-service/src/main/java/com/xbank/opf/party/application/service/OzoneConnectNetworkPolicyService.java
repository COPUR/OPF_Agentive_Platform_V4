package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.EvaluateOzoneConnectNetworkPolicyUseCase;
import com.xbank.opf.party.domain.model.OzoneConnectAccessContext;
import com.xbank.opf.party.domain.model.OzoneConnectAccessDecision;
import com.xbank.opf.party.domain.model.OzoneConnectAccessDeniedException;
import com.xbank.opf.party.domain.model.OzoneConnectAllowlistAuditRecord;
import com.xbank.opf.party.domain.model.OzoneConnectAllowlistPolicy;
import com.xbank.opf.party.domain.model.OzoneConnectSecurityValidationReport;
import com.xbank.opf.party.domain.model.OzoneConnectSecurityValidationReport.SecurityValidationCaseResult;
import com.xbank.opf.party.domain.model.OzoneConnectSecurityValidationRequest;
import com.xbank.opf.party.domain.port.out.OzoneConnectAllowlistAuditPort;
import com.xbank.opf.party.domain.port.out.OzoneConnectSecurityValidationStorePort;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Pure Java 25 application service enforcing Nebras mandatory API Hub egress IP allowlisting,
 * X-Forwarded-For spoofing rejection, direct-origin blocking, defence-in-depth API Hub identity pinning,
 * and idempotent production Security Validation tests 1-4 (OPF-141).
 */
public class OzoneConnectNetworkPolicyService implements EvaluateOzoneConnectNetworkPolicyUseCase {

    private static final Set<String> KNOWN_OZONE_CONNECT_SUBPATHS = Set.of(
            "/open-banking/v3.1/aisp/",
            "/open-banking/v3.1/pisp/",
            "/open-banking/v3.1/vrp/",
            "/open-banking/v3.1/bulk/",
            "/open-banking/v3.1/insurance/",
            "/open-banking/v3.1/fx/",
            "/open-banking/v3.1/webhooks/",
            "/souq/tpps",
            "/souq/trust-framework",
            "/ozone-connect/v1/connectivity-check"
    );

    private final OzoneConnectAllowlistPolicy policy;
    private final OzoneConnectAllowlistAuditPort auditPort;
    private final OzoneConnectSecurityValidationStorePort validationStorePort;
    private final Clock clock;

    public OzoneConnectNetworkPolicyService(
            OzoneConnectAllowlistPolicy policy,
            OzoneConnectAllowlistAuditPort auditPort,
            OzoneConnectSecurityValidationStorePort validationStorePort,
            Clock clock
    ) {
        this.policy = Objects.requireNonNull(policy, "policy is required");
        this.auditPort = Objects.requireNonNull(auditPort, "auditPort is required");
        this.validationStorePort = Objects.requireNonNull(validationStorePort, "validationStorePort is required");
        this.clock = Objects.requireNonNull(clock, "clock is required");
    }

    @Override
    public OzoneConnectAllowlistPolicy policy() {
        return policy;
    }

    @Override
    public boolean isProtectedOzoneConnectPath(String requestPath) {
        return policy.enabled() && policy.coversPath(requestPath);
    }

    @Override
    public OzoneConnectAccessDecision evaluateAccess(OzoneConnectAccessContext context) {
        Objects.requireNonNull(context, "context is required");
        Instant now = Instant.now(clock);
        String realSourceIp = context.realSourceIp() == null ? "" : context.realSourceIp().trim();
        boolean forwardedIgnored = context.hasForwardedIpHeader();
        String method = context.httpMethod() == null ? "GET" : context.httpMethod().trim();
        String path = context.requestPath() == null ? "/" : context.requestPath().trim();
        String interactionId = context.interactionId() == null || context.interactionId().isBlank()
                ? UUID.randomUUID().toString()
                : context.interactionId().trim();

        if (!policy.enabled()) {
            OzoneConnectAllowlistAuditRecord audit = appendAudit(
                    realSourceIp, forwardedIgnored, method, path, context.mtlsCertificatePresented(),
                    OzoneConnectAllowlistAuditRecord.Outcome.ACCEPTED, "ALLOWLIST_FEATURE_DISABLED", interactionId, now
            );
            return new OzoneConnectAccessDecision(
                    true, "ALLOWLIST_FEATURE_DISABLED", policy.environment(), realSourceIp,
                    forwardedIgnored, audit.auditId(), audit.sequence(), audit.entryHash(), now
            );
        }

        // 1. Direct-to-origin isolation check when CDN/WAF/gateway enforces edge perimeter
        if (policy.requireEdgeGatewayIsolation()) {
            boolean trustedPrincipal = context.edgeGatewayPrincipal() == null
                    || context.edgeGatewayPrincipal().isBlank()
                    || policy.isTrustedEdgePrincipal(context.edgeGatewayPrincipal());
            if (!context.edgeGatewayVerified() || !trustedPrincipal) {
                throw deny(
                        realSourceIp, forwardedIgnored, method, path, context.mtlsCertificatePresented(),
                        "DIRECT_ORIGIN_ACCESS_BLOCKED",
                        "Direct origin connection refused: traffic must traverse the allowlist-enforcing edge gateway",
                        403, interactionId, now
                );
            }
        }

        // 2. Real source IP allowlist check (never trusts X-Forwarded-For or X-Real-IP)
        if (!policy.isValidHostIp(realSourceIp) || !policy.isAllowlistedSourceIp(realSourceIp)) {
            boolean spoofedAllowlistedHeader = containsAllowlistedIpInHeader(context.xForwardedFor())
                    || containsAllowlistedIpInHeader(context.xRealIp());
            String reasonCode = spoofedAllowlistedHeader
                    ? "SOURCE_IP_SPOOFING_ATTEMPT_BLOCKED"
                    : "SOURCE_IP_NOT_ALLOWLISTED";
            String message = spoofedAllowlistedHeader
                    ? "Ozone Connect blocked request: X-Forwarded-For/X-Real-IP ignored; real source IP is not allowlisted"
                    : "Ozone Connect blocked request: real source IP is not in the environment API Hub egress allowlist";
            throw deny(
                    realSourceIp, forwardedIgnored, method, path, context.mtlsCertificatePresented(),
                    reasonCode, message, 403, interactionId, now
            );
        }

        // 3. Inbound mTLS requirement across the entire Ozone Connect Base URL (including connectivity-check)
        if (!context.mtlsCertificatePresented()) {
            String reason = path.startsWith("/ozone-connect/v1/connectivity-check")
                    ? "CONNECTIVITY_CHECK_MTLS_REQUIRED"
                    : "MTLS_CLIENT_CERTIFICATE_REQUIRED";
            throw deny(
                    realSourceIp, forwardedIgnored, method, path, false,
                    reason,
                    "Inbound mutual-TLS client certificate is mandatory across all Ozone Connect endpoints",
                    403, interactionId, now
            );
        }

        // 4. Defence-in-depth second control: API Hub identity pinning (certificate DN or JWT subject)
        if (policy.isPrimaryApiHubEgressIp(realSourceIp)
                && !policy.matchesPinnedApiHubIdentity(
                        context.clientCertificateSubject(), context.jwtSubjectOrClientId())) {
            throw deny(
                    realSourceIp, forwardedIgnored, method, path, true,
                    "API_HUB_IDENTITY_PINNING_FAILED",
                    "Presented certificate/JWT subject does not match pinned Nebras API Hub identity",
                    403, interactionId, now
            );
        }

        // 5. Unknown path under Ozone Connect Base URL fails closed
        if (!isKnownOzoneConnectSubpath(path)) {
            throw deny(
                    realSourceIp, forwardedIgnored, method, path, true,
                    "UNKNOWN_OZONE_CONNECT_PATH_REJECTED",
                    "Unmapped path under Ozone Connect Base URL rejected fail-closed",
                    404, interactionId, now
            );
        }

        OzoneConnectAllowlistAuditRecord audit = appendAudit(
                realSourceIp, forwardedIgnored, method, path, true,
                OzoneConnectAllowlistAuditRecord.Outcome.ACCEPTED, "ALLOWED_API_HUB_EGRESS", interactionId, now
        );
        return new OzoneConnectAccessDecision(
                true,
                "ALLOWED_API_HUB_EGRESS",
                policy.environment(),
                realSourceIp,
                forwardedIgnored,
                audit.auditId(),
                audit.sequence(),
                audit.entryHash(),
                now
        );
    }

    @Override
    public synchronized OzoneConnectSecurityValidationReport runSecurityValidation(
            OzoneConnectSecurityValidationRequest request
    ) {
        Objects.requireNonNull(request, "request is required");
        if (request.idempotencyKey() == null || request.idempotencyKey().isBlank()) {
            Instant now = Instant.now(clock);
            throw deny(
                    "", false, "POST", "/internal/sca/ozone-connect/security-validation", true,
                    "MISSING_IDEMPOTENCY_KEY", "Idempotency-Key header is required for Security Validation runs",
                    400, request.interactionId(), now
            );
        }
        String cleanKey = request.idempotencyKey().trim();
        String fingerprint = request.payloadFingerprint();

        Optional<OzoneConnectSecurityValidationReport> existing = validationStorePort.findByIdempotencyKey(cleanKey);
        if (existing.isPresent()) {
            OzoneConnectSecurityValidationReport stored = existing.get();
            if (!Objects.equals(stored.payloadFingerprint(), fingerprint)) {
                Instant now = Instant.now(clock);
                OzoneConnectAllowlistAuditRecord conflictAudit = appendAudit(
                        "", false, "POST", "/internal/sca/ozone-connect/security-validation", true,
                        OzoneConnectAllowlistAuditRecord.Outcome.BLOCKED, "IDEMPOTENCY_KEY_PAYLOAD_CONFLICT",
                        request.interactionId(), now
                );
                throw new OzoneConnectAccessDeniedException(
                        "IDEMPOTENCY_KEY_PAYLOAD_CONFLICT",
                        "Idempotency-Key already bound to a different Security Validation payload",
                        409,
                        conflictAudit.auditId(),
                        conflictAudit.sequence(),
                        conflictAudit.entryHash()
                );
            }
            return stored.asIdempotentReplay(auditPort.headHash());
        }

        String nonAllowlistedIp = defaultIfBlank(request.nonAllowlistedSourceIp(), "203.0.113.99");
        String testerIp = resolveTesterIp(request.temporarilyAllowlistedTesterIp());
        String c4Subject = defaultIfBlank(
                request.apiHubCertSubject(),
                "CN=c4.apihub.nebras-open-finance.ae,O=Nebras Open Finance,C=AE"
        );
        String tfSubject = defaultIfBlank(
                request.trustFrameworkCertSubject(),
                "CN=tpp.participant.trustframework.ae,O=Regulated TPP,C=AE"
        );
        String edgePrincipal = policy.trustedEdgePrincipals().stream()
                .findFirst()
                .orElse("spiffe://cluster.local/ns/opf-sandbox/sa/kong-gateway");
        String baseInteraction = defaultIfBlank(request.interactionId(), UUID.randomUUID().toString());

        // Build an isolated ephemeral policy mirror that includes the temporary pen-tester IP for tests 2-4
        java.util.LinkedHashSet<String> effectiveTesters = new java.util.LinkedHashSet<>(policy.temporaryTesterIps());
        if (OzoneConnectAllowlistPolicy.isStrictHostIpv4(testerIp)) {
            effectiveTesters.add(OzoneConnectAllowlistPolicy.normalizeHostIpv4(testerIp));
        }
        OzoneConnectAllowlistPolicy harnessPolicy = new OzoneConnectAllowlistPolicy(
                true,
                policy.environment(),
                policy.allowedEgressIps().isEmpty()
                        ? Set.of(OzoneConnectAllowlistPolicy.NEBRAS_PRODUCTION_EGRESS_IP)
                        : policy.allowedEgressIps(),
                effectiveTesters,
                true,
                Set.of(edgePrincipal),
                policy.requireApiHubPinning(),
                policy.pinnedApiHubCertificateSubjects().isEmpty()
                        ? Set.of(c4Subject)
                        : policy.pinnedApiHubCertificateSubjects(),
                policy.pinnedApiHubJwtSubjects().isEmpty()
                        ? Set.of("nebras-api-hub-c4")
                        : policy.pinnedApiHubJwtSubjects(),
                Set.of("/open-banking/", "/souq/", "/ozone-connect/"),
                policy.maxAuditReturnItems()
        );

        List<SecurityValidationCaseResult> cases = new ArrayList<>(4);

        // Test 1: Non-allowlisted external IP WITH a valid Trust Framework certificate MUST be blocked (403)
        cases.add(runExpectedRejectionCase(
                harnessPolicy,
                "SEC-VAL-01",
                "Non-allowlisted external source IP blocked even with valid Trust Framework certificate",
                new OzoneConnectAccessContext(
                        nonAllowlistedIp, null, null, "GET", "/open-banking/v3.1/aisp/accounts",
                        true, tfSubject, "tpp-tf-cert", true, edgePrincipal, baseInteraction + "-t1"
                ),
                403,
                "SOURCE_IP_NOT_ALLOWLISTED"
        ));

        // Test 2: Temporarily allowlisted pen-tester IP WITHOUT client certificate on Open Finance API MUST fail (403)
        cases.add(runExpectedRejectionCase(
                harnessPolicy,
                "SEC-VAL-02",
                "Temporarily allowlisted tester IP rejected when inbound mTLS client certificate is absent",
                new OzoneConnectAccessContext(
                        testerIp, null, null, "GET", "/open-banking/v3.1/aisp/accounts",
                        false, null, null, true, edgePrincipal, baseInteraction + "-t2"
                ),
                403,
                "MTLS_CLIENT_CERTIFICATE_REQUIRED"
        ));

        // Test 3: Temporarily allowlisted pen-tester IP calling connectivity-check endpoint WITHOUT mTLS MUST fail (403)
        cases.add(runExpectedRejectionCase(
                harnessPolicy,
                "SEC-VAL-03",
                "Connectivity-check endpoint under Ozone Connect Base URL rejects unauthenticated/no-mTLS probe",
                new OzoneConnectAccessContext(
                        testerIp, null, null, "GET", "/ozone-connect/v1/connectivity-check/probe",
                        false, null, null, true, edgePrincipal, baseInteraction + "-t3"
                ),
                403,
                "CONNECTIVITY_CHECK_MTLS_REQUIRED"
        ));

        // Test 4: Temporarily allowlisted pen-tester IP with mTLS calling unknown path under Base URL MUST fail (404)
        cases.add(runExpectedRejectionCase(
                harnessPolicy,
                "SEC-VAL-04",
                "Unknown path under Ozone Connect Base URL rejected fail-closed without origin leak",
                new OzoneConnectAccessContext(
                        testerIp, null, null, "GET", "/ozone-connect/v1/unmapped-admin-probe",
                        true, c4Subject, "nebras-api-hub-c4", true, edgePrincipal, baseInteraction + "-t4"
                ),
                404,
                "UNKNOWN_OZONE_CONNECT_PATH_REJECTED"
        ));

        boolean allPassed = cases.stream().allMatch(SecurityValidationCaseResult::passed);
        Instant completedAt = Instant.now(clock);
        OzoneConnectSecurityValidationReport report = new OzoneConnectSecurityValidationReport(
                "secval-" + UUID.randomUUID(),
                cleanKey,
                fingerprint,
                harnessPolicy.environment(),
                allPassed,
                false,
                cases,
                auditPort.headHash(),
                completedAt
        );
        return validationStorePort.save(report);
    }

    @Override
    public List<OzoneConnectAllowlistAuditRecord> getRecentAuditTrail(int requestedLimit) {
        int bounded = requestedLimit <= 0
                ? policy.maxAuditReturnItems()
                : Math.min(requestedLimit, policy.maxAuditReturnItems());
        return auditPort.findRecent(bounded);
    }

    @Override
    public String currentAuditHeadHash() {
        return auditPort.headHash();
    }

    @Override
    public boolean verifyAuditIntegrity() {
        return auditPort.verifyChainIntegrity();
    }

    private SecurityValidationCaseResult runExpectedRejectionCase(
            OzoneConnectAllowlistPolicy harnessPolicy,
            String testId,
            String description,
            OzoneConnectAccessContext ctx,
            int expectedHttpStatus,
            String expectedReasonCode
    ) {
        OzoneConnectNetworkPolicyService delegate = new OzoneConnectNetworkPolicyService(
                harnessPolicy, auditPort, validationStorePort, clock
        );
        try {
            OzoneConnectAccessDecision unexpected = delegate.evaluateAccess(ctx);
            return new SecurityValidationCaseResult(
                    testId, description, ctx.realSourceIp(), ctx.requestPath(),
                    200, unexpected.reasonCode(), false, unexpected.auditHash()
            );
        } catch (OzoneConnectAccessDeniedException ex) {
            boolean passed = ex.httpStatus() == expectedHttpStatus
                    && expectedReasonCode.equals(ex.reasonCode());
            return new SecurityValidationCaseResult(
                    testId, description, ctx.realSourceIp(), ctx.requestPath(),
                    ex.httpStatus(), ex.reasonCode(), passed, ex.auditHash()
            );
        }
    }

    private boolean containsAllowlistedIpInHeader(String rawHeader) {
        if (rawHeader == null || rawHeader.isBlank()) {
            return false;
        }
        for (String token : rawHeader.split(",")) {
            String candidate = token.trim();
            if (policy.isAllowlistedSourceIp(candidate)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isKnownOzoneConnectSubpath(String path) {
        for (String known : KNOWN_OZONE_CONNECT_SUBPATHS) {
            if (path.startsWith(known)) {
                return true;
            }
        }
        return false;
    }

    private String resolveTesterIp(String requestedTesterIp) {
        if (requestedTesterIp != null && !requestedTesterIp.isBlank()) {
            return requestedTesterIp.trim();
        }
        return policy.temporaryTesterIps().stream().findFirst().orElse("198.51.100.250");
    }

    private static String defaultIfBlank(String val, String fallback) {
        return val == null || val.isBlank() ? fallback : val.trim();
    }

    private OzoneConnectAccessDeniedException deny(
            String realSourceIp,
            boolean forwardedIgnored,
            String method,
            String path,
            boolean mtlsPresented,
            String reasonCode,
            String message,
            int httpStatus,
            String interactionId,
            Instant now
    ) {
        OzoneConnectAllowlistAuditRecord audit = appendAudit(
                realSourceIp,
                forwardedIgnored,
                method,
                path,
                mtlsPresented,
                OzoneConnectAllowlistAuditRecord.Outcome.BLOCKED,
                reasonCode,
                interactionId,
                now
        );
        return new OzoneConnectAccessDeniedException(
                reasonCode,
                message,
                httpStatus,
                audit.auditId(),
                audit.sequence(),
                audit.entryHash()
        );
    }

    private OzoneConnectAllowlistAuditRecord appendAudit(
            String realSourceIp,
            boolean forwardedIgnored,
            String method,
            String path,
            boolean mtlsPresented,
            OzoneConnectAllowlistAuditRecord.Outcome outcome,
            String reasonCode,
            String interactionId,
            Instant now
    ) {
        return auditPort.append(
                "oca-" + UUID.randomUUID(),
                policy.environment(),
                realSourceIp,
                forwardedIgnored,
                method,
                path,
                mtlsPresented,
                outcome,
                reasonCode,
                interactionId,
                now
        );
    }
}
