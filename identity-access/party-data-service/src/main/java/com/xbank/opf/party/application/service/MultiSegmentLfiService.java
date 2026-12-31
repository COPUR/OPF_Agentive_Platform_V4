package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.ManageMultiSegmentLfiUseCase;
import com.xbank.opf.party.domain.model.LfiCustomerSegment;
import com.xbank.opf.party.domain.model.LfiSegmentTenant;
import com.xbank.opf.party.domain.model.MultiSegmentLfiException;
import com.xbank.opf.party.domain.model.SegmentBoundConsent;
import com.xbank.opf.party.domain.model.SegmentConsentState;
import com.xbank.opf.party.domain.model.SegmentedAccountsQueryResult;
import com.xbank.opf.party.domain.model.SegmentedBankAccount;
import com.xbank.opf.party.domain.model.TenantDiscoveryResult;
import com.xbank.opf.party.domain.model.TenantDiscoveryStrategy;
import com.xbank.opf.party.domain.model.TenantRegistrationReceipt;
import com.xbank.opf.party.domain.port.out.MultiSegmentLfiPort;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Pure Java 25 application service resolving multi-segment LFI API Hub tenants (Retail, SME, Corporate)
 * in a single bulk query without N+1 loops and enforcing strict segment-bound consent account isolation.
 */
public final class MultiSegmentLfiService implements ManageMultiSegmentLfiUseCase {

    private final MultiSegmentLfiPort port;
    private final int maxTenantsPerLfi;
    private final int maxTotalTenants;
    private final int maxAccounts;
    private final int maxConsents;
    private final int maxPageSize;
    private final long consentTtlMinutes;
    private final boolean enabled;
    private final Clock clock;

    public MultiSegmentLfiService(
            MultiSegmentLfiPort port,
            int maxTenantsPerLfi,
            int maxTotalTenants,
            int maxAccounts,
            int maxConsents,
            int maxPageSize,
            long consentTtlMinutes,
            boolean enabled
    ) {
        this(
                port,
                maxTenantsPerLfi,
                maxTotalTenants,
                maxAccounts,
                maxConsents,
                maxPageSize,
                consentTtlMinutes,
                enabled,
                Clock.systemUTC()
        );
    }

    public MultiSegmentLfiService(
            MultiSegmentLfiPort port,
            int maxTenantsPerLfi,
            int maxTotalTenants,
            int maxAccounts,
            int maxConsents,
            int maxPageSize,
            long consentTtlMinutes,
            boolean enabled,
            Clock clock
    ) {
        this.port = Objects.requireNonNull(port, "port");
        this.maxTenantsPerLfi = maxTenantsPerLfi;
        this.maxTotalTenants = maxTotalTenants;
        this.maxAccounts = maxAccounts;
        this.maxConsents = maxConsents;
        this.maxPageSize = maxPageSize;
        this.consentTtlMinutes = consentTtlMinutes;
        this.enabled = enabled;
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public TenantRegistrationReceipt registerSegmentTenant(String idempotencyKey, LfiSegmentTenant tenant) {
        ensureEnabled();
        String key = requireText("idempotencyKey", idempotencyKey);
        if (tenant == null) {
            throw MultiSegmentLfiException.badRequest("INVALID_MULTI_SEGMENT_REQUEST", "tenant is required");
        }
        MultiSegmentLfiPort.UpsertResult<LfiSegmentTenant> result = port.registerTenantIdempotently(
                key, tenant.payloadFingerprint(), tenant, maxTenantsPerLfi, maxTotalTenants
        );
        if (result.conflict()) {
            throw MultiSegmentLfiException.conflict(
                    "IDEMPOTENCY_PAYLOAD_CONFLICT",
                    "Idempotency-Key was already used with a different LFI segment tenant payload"
            );
        }
        return new TenantRegistrationReceipt(result.record(), result.duplicate(), 1);
    }

    @Override
    public SegmentedBankAccount registerSegmentedAccount(SegmentedBankAccount account) {
        ensureEnabled();
        if (account == null) {
            throw MultiSegmentLfiException.badRequest("INVALID_MULTI_SEGMENT_REQUEST", "account is required");
        }
        LfiSegmentTenant tenant = port.findActiveTenantForSegment(account.lfiCode(), account.segment())
                .orElseThrow(() -> MultiSegmentLfiException.notFound(
                        "SEGMENT_TENANT_NOT_FOUND",
                        "No active tenant registered for LFI " + account.lfiCode() + " segment " + account.segment()
                ));
        if (!tenant.tenantId().equals(account.tenantId())) {
            throw MultiSegmentLfiException.badRequest(
                    "TENANT_SEGMENT_MISMATCH",
                    "Account tenantId does not match registered segment tenant for " + account.segment()
            );
        }
        return port.saveSegmentedAccount(account, maxAccounts);
    }

    @Override
    public SegmentBoundConsent createSegmentConsent(
            String idempotencyKey,
            String lfiCode,
            LfiCustomerSegment segment,
            String psuId,
            String tppId
    ) {
        ensureEnabled();
        String key = requireText("idempotencyKey", idempotencyKey);
        String normLfi = requireText("lfiCode", lfiCode).toUpperCase(Locale.ROOT);
        if (segment == null) {
            throw MultiSegmentLfiException.badRequest("INVALID_MULTI_SEGMENT_REQUEST", "segment is required");
        }
        String normPsu = requireText("psuId", psuId);
        String normTpp = requireText("tppId", tppId);

        LfiSegmentTenant tenant = port.findActiveTenantForSegment(normLfi, segment)
                .orElseThrow(() -> MultiSegmentLfiException.notFound(
                        "SEGMENT_TENANT_NOT_FOUND",
                        "No active tenant registered for LFI " + normLfi + " segment " + segment
                ));

        Instant now = clock.instant();
        SegmentBoundConsent candidate = new SegmentBoundConsent(
                "scns-" + UUID.randomUUID().toString().substring(0, 12),
                normLfi,
                tenant.tenantId(),
                segment,
                normPsu,
                normTpp,
                SegmentConsentState.AUTHORISED,
                now.plus(Duration.ofMinutes(consentTtlMinutes)),
                now
        );
        String fingerprint = normLfi + "|" + segment.name() + "|" + normPsu + "|" + normTpp;
        MultiSegmentLfiPort.UpsertResult<SegmentBoundConsent> res =
                port.saveSegmentConsentIdempotently(key, fingerprint, candidate, maxConsents);
        if (res.conflict()) {
            throw MultiSegmentLfiException.conflict(
                    "IDEMPOTENCY_PAYLOAD_CONFLICT",
                    "Idempotency-Key was already used for a different segment consent payload"
            );
        }
        return res.record();
    }

    @Override
    public TenantDiscoveryResult discoverAccountTenant(
            String lfiCode,
            String iban,
            Optional<LfiCustomerSegment> segmentHint
    ) {
        ensureEnabled();
        String normLfi = requireText("lfiCode", lfiCode).toUpperCase(Locale.ROOT);
        String normIban = SegmentedBankAccount.validateIban(iban);

        // Single bulk directory + account lookup (1 query total across all segment tenants of the LFI; zero N+1)
        MultiSegmentLfiPort.BankTenantDirectorySnapshot snapshot =
                port.findDirectoryAndAccountSnapshot(normLfi, normIban);
        if (snapshot.activeTenants().isEmpty()) {
            throw MultiSegmentLfiException.notFound(
                    "LFI_TENANTS_NOT_FOUND",
                    "No active API Hub tenants registered for LFI: " + normLfi
            );
        }

        SegmentedBankAccount account = snapshot.matchedAccount()
                .orElseThrow(() -> MultiSegmentLfiException.notFound(
                        "ACCOUNT_NOT_FOUND_IN_LFI_TENANTS",
                        "IBAN not found in any active segment tenant of LFI " + normLfi
                ));

        List<LfiSegmentTenant> orderedTenants = new ArrayList<>(snapshot.activeTenants());
        orderedTenants.sort(Comparator.comparingInt(t -> t.segment().ordinal()));

        Optional<LfiCustomerSegment> hint = segmentHint == null ? Optional.empty() : segmentHint;
        if (hint.isPresent() && hint.get() == account.segment()) {
            LfiSegmentTenant direct = orderedTenants.stream()
                    .filter(t -> t.segment() == hint.get())
                    .findFirst()
                    .orElseThrow(() -> MultiSegmentLfiException.notFound(
                            "SEGMENT_TENANT_NOT_FOUND",
                            "Segment tenant missing for " + hint.get()
                    ));
            return new TenantDiscoveryResult(
                    normLfi,
                    normIban,
                    TenantDiscoveryStrategy.DIRECT_SEGMENT_MATCH,
                    direct,
                    List.of(direct.tenantId()),
                    direct.segment(),
                    direct.copEndpointUri(),
                    direct.accountsEndpointUri(),
                    1,
                    clock.instant()
            );
        }

        // Standard multi-tenant fallback evaluation in canonical RETAIL -> SME -> CORPORATE order
        List<String> tried = new ArrayList<>(orderedTenants.size());
        LfiSegmentTenant selected = null;
        for (LfiSegmentTenant candidate : orderedTenants) {
            tried.add(candidate.tenantId());
            if (candidate.tenantId().equals(account.tenantId()) && candidate.segment() == account.segment()) {
                selected = candidate;
                break;
            }
        }
        if (selected == null) {
            throw MultiSegmentLfiException.notFound(
                    "ACCOUNT_NOT_FOUND_IN_LFI_TENANTS",
                    "Account segment tenant inactive for LFI " + normLfi
            );
        }

        return new TenantDiscoveryResult(
                normLfi,
                normIban,
                TenantDiscoveryStrategy.MULTI_TENANT_FALLBACK_SCAN,
                selected,
                tried,
                selected.segment(),
                selected.copEndpointUri(),
                selected.accountsEndpointUri(),
                1,
                clock.instant()
        );
    }

    @Override
    public SegmentedAccountsQueryResult queryAuthorisedSegmentAccounts(
            String consentId,
            String requestingTppId,
            Optional<LfiCustomerSegment> requestedSegmentOverride
    ) {
        ensureEnabled();
        String normConsentId = requireText("consentId", consentId);
        String normTpp = requireText("requestingTppId", requestingTppId);

        SegmentBoundConsent consent = port.findConsentById(normConsentId)
                .orElseThrow(() -> MultiSegmentLfiException.notFound(
                        "SEGMENT_CONSENT_NOT_FOUND",
                        "Segment-bound consent not found: " + normConsentId
                ));

        if (!consent.tppId().equals(normTpp)) {
            throw MultiSegmentLfiException.forbidden(
                    "SEGMENT_CONSENT_TPP_MISMATCH",
                    "Consent is not bound to requesting TPP"
            );
        }
        Instant now = clock.instant();
        if (!consent.isActiveAt(now)) {
            throw MultiSegmentLfiException.forbidden(
                    "SEGMENT_CONSENT_INACTIVE",
                    "Segment-bound consent is expired or revoked"
            );
        }

        Optional<LfiCustomerSegment> override =
                requestedSegmentOverride == null ? Optional.empty() : requestedSegmentOverride;
        if (override.isPresent() && override.get() != consent.authorisedSegment()) {
            throw MultiSegmentLfiException.forbidden(
                    "CROSS_SEGMENT_ACCESS_DENIED",
                    "Consent authorised strictly for segment " + consent.authorisedSegment()
                            + "; cross-segment access to " + override.get() + " is forbidden"
            );
        }

        List<SegmentedBankAccount> isolatedAccounts = port.findAccountsForSegmentConsent(
                consent.lfiCode(),
                consent.tenantId(),
                consent.authorisedSegment(),
                consent.psuId(),
                maxPageSize
        );
        return new SegmentedAccountsQueryResult(
                consent.consentId(),
                consent.tenantId(),
                consent.authorisedSegment(),
                isolatedAccounts,
                1,
                now
        );
    }

    private static String requireText(String field, String value) {
        if (value == null || value.isBlank()) {
            throw MultiSegmentLfiException.badRequest("INVALID_MULTI_SEGMENT_REQUEST", field + " must not be blank");
        }
        return value.trim();
    }

    private void ensureEnabled() {
        if (!enabled) {
            throw MultiSegmentLfiException.disabled("Multi-segment LFI API Hub support is disabled by configuration");
        }
    }
}
