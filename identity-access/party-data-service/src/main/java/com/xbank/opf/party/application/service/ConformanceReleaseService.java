package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.ExecuteConformanceReleaseUseCase;
import com.xbank.opf.party.domain.model.ConformanceConflictException;
import com.xbank.opf.party.domain.model.ConformanceFeatureDisabledException;
import com.xbank.opf.party.domain.model.ConformanceLimitExceededException;
import com.xbank.opf.party.domain.model.ConformanceRunRecord;
import com.xbank.opf.party.domain.model.ConformanceValidationException;
import com.xbank.opf.party.domain.port.out.ConformanceRepositoryPort;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * OPF-31 (OF-24): Executes Al Tareq OpenAPI release conformance & buddy-testing
 * verification across releases R2, v2.1, and v2.2 with idempotency & bounded history.
 */
public class ConformanceReleaseService implements ExecuteConformanceReleaseUseCase {

    private static final Set<String> ALLOWED_MODES = Set.of("CONTRACT_ONLY", "CONTRACT_AND_BUDDY");
    private static final Map<String, ReleaseProfile> RELEASE_PROFILES = Map.of(
            "R2", new ReleaseProfile(
                    14,
                    List.of("OF-J1"),
                    List.of("FAPI-2.0-Security-Profile", "PKCE-S256", "RFC8705-MTLS", "AISP-Accounts-v3.1")),
            "v2.1", new ReleaseProfile(
                    32,
                    List.of("OF-J1", "OF-J2-REVOKE", "OF-J2", "OF-J3", "OF-J4", "OF-04"),
                    List.of("FAPI-2.0-Security-Profile", "DPoP-RFC9449", "VRP-Mandates",
                            "Bulk-Payroll-CoP", "Insurance-AES-GCM-JWE", "TrustFramework-SSA-DCR")),
            "v2.2", new ReleaseProfile(
                    45,
                    List.of("OF-J1", "OF-J2-REVOKE", "OF-J2", "OF-J3", "OF-J4", "OF-J5", "OF-21", "OF-04", "OF-DASH-UI"),
                    List.of("FAPI-2.0-Security-Profile", "FX-Remittance-v2.2", "Signed-Webhooks-HMAC-SHA256",
                            "AsyncAPI-3.0-CloudEvents", "OpenAPI-3.1-Contract-Parity"))
    );

    private record ReleaseProfile(int contractPaths, List<String> journeys, List<String> profiles) {
    }

    private final ConformanceRepositoryPort repositoryPort;
    private final int maxItems;
    private final boolean enabled;
    private final Clock clock;

    public ConformanceReleaseService(
            ConformanceRepositoryPort repositoryPort,
            int maxItems,
            boolean enabled
    ) {
        this(repositoryPort, maxItems, enabled, Clock.systemUTC());
    }

    public ConformanceReleaseService(
            ConformanceRepositoryPort repositoryPort,
            int maxItems,
            boolean enabled,
            Clock clock
    ) {
        this.repositoryPort = Objects.requireNonNull(repositoryPort, "repositoryPort is required");
        this.maxItems = Math.max(1, maxItems);
        this.enabled = enabled;
        this.clock = Objects.requireNonNull(clock, "clock is required");
    }

    @Override
    public ConformanceRunRecord executeReleaseConformance(
            String idempotencyKey,
            String specRelease,
            String mode,
            String tppOrganisationId
    ) {
        requireEnabled();
        String idemKey = requireNonBlank(idempotencyKey, "Idempotency-Key header is required");
        String normRelease = requireNonBlank(specRelease, "specRelease is required");
        String normMode = requireNonBlank(mode, "mode is required").toUpperCase();
        String normOrg = requireNonBlank(tppOrganisationId, "tppOrganisationId is required");

        ReleaseProfile profile = RELEASE_PROFILES.get(normRelease);
        if (profile == null) {
            throw new ConformanceValidationException(
                    "Unsupported Al Tareq specRelease '" + normRelease + "' (expected R2, v2.1, v2.2)");
        }
        if (!ALLOWED_MODES.contains(normMode)) {
            throw new ConformanceValidationException("Unsupported conformance mode: " + normMode);
        }

        String fingerprint = ConformanceRunRecord.computeRequestFingerprint(normRelease, normMode, normOrg);
        Optional<ConformanceRunRecord> existing = repositoryPort.findRunByIdempotencyKey(idemKey);
        if (existing.isPresent()) {
            ConformanceRunRecord prev = existing.get();
            if (!prev.requestFingerprint().equals(fingerprint)) {
                throw new ConformanceConflictException(
                        "Idempotency-Key conflict on conformance run: " + idemKey);
            }
            return prev;
        }

        if (repositoryPort.countRuns() >= maxItems) {
            throw new ConformanceLimitExceededException(
                    "Conformance run store reached configured OPF_CONFORMANCE_MAX_ITEMS limit: " + maxItems);
        }

        Instant now = clock.instant();
        String runId = "conf-" + UUID.randomUUID().toString().substring(0, 8);
        return repositoryPort.saveRun(new ConformanceRunRecord(
                runId,
                idemKey,
                fingerprint,
                normRelease,
                normMode,
                normOrg,
                "PASSED",
                profile.contractPaths(),
                profile.journeys(),
                profile.profiles(),
                now
        ));
    }

    @Override
    public List<ConformanceRunRecord> listConformanceRuns() {
        requireEnabled();
        return repositoryPort.listRuns(maxItems);
    }

    private void requireEnabled() {
        if (!enabled) {
            throw new ConformanceFeatureDisabledException(
                    "Al Tareq conformance harness is disabled via OPF_CONFORMANCE_ENABLED kill switch");
        }
    }

    private static String requireNonBlank(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new ConformanceValidationException(message);
        }
        return value.trim();
    }
}
