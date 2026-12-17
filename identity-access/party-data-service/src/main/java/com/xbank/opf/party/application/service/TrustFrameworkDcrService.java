package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.ManageTrustFrameworkDcrUseCase;
import com.xbank.opf.party.domain.model.DynamicClientRegistration;
import com.xbank.opf.party.domain.model.SoftwareStatementAssertion;
import com.xbank.opf.party.domain.model.TrustFrameworkConflictException;
import com.xbank.opf.party.domain.model.TrustFrameworkFeatureDisabledException;
import com.xbank.opf.party.domain.model.TrustFrameworkLimitExceededException;
import com.xbank.opf.party.domain.model.TrustFrameworkNotFoundException;
import com.xbank.opf.party.domain.model.TrustFrameworkOutboxEvent;
import com.xbank.opf.party.domain.model.TrustFrameworkParticipant;
import com.xbank.opf.party.domain.model.TrustFrameworkRole;
import com.xbank.opf.party.domain.model.TrustFrameworkRoleViolationException;
import com.xbank.opf.party.domain.model.TrustFrameworkStatus;
import com.xbank.opf.party.domain.model.TrustFrameworkValidationException;
import com.xbank.opf.party.domain.port.out.SoftwareStatementVerifierPort;
import com.xbank.opf.party.domain.port.out.TrustFrameworkRepositoryPort;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * OPF-27 (OF-04): Orchestrates Al Tareq Trust Framework participant directory,
 * Software Statement Assertion (SSA) validation, idempotent role-scoped DCR
 * (BDSP, BSIP, INSURANCE), negative cross-role guards, and CloudEvents outbox.
 */
public class TrustFrameworkDcrService implements ManageTrustFrameworkDcrUseCase {

    private final TrustFrameworkRepositoryPort repositoryPort;
    private final SoftwareStatementVerifierPort ssaVerifierPort;
    private final int maxItems;
    private final boolean enabled;
    private final Clock clock;

    public TrustFrameworkDcrService(
            TrustFrameworkRepositoryPort repositoryPort,
            SoftwareStatementVerifierPort ssaVerifierPort,
            int maxItems,
            boolean enabled
    ) {
        this(repositoryPort, ssaVerifierPort, maxItems, enabled, Clock.systemUTC());
    }

    public TrustFrameworkDcrService(
            TrustFrameworkRepositoryPort repositoryPort,
            SoftwareStatementVerifierPort ssaVerifierPort,
            int maxItems,
            boolean enabled,
            Clock clock
    ) {
        this.repositoryPort = Objects.requireNonNull(repositoryPort, "repositoryPort is required");
        this.ssaVerifierPort = Objects.requireNonNull(ssaVerifierPort, "ssaVerifierPort is required");
        this.maxItems = Math.max(1, maxItems);
        this.enabled = enabled;
        this.clock = Objects.requireNonNull(clock, "clock is required");
    }

    @Override
    public TrustFrameworkParticipant registerParticipant(
            String organisationName,
            String jurisdiction,
            String directoryId,
            Set<TrustFrameworkRole> roles,
            String jwksUri
    ) {
        requireEnabled();
        String normDirectoryId = requireNonBlank(directoryId, "directoryId is required");
        if (roles == null || roles.isEmpty()) {
            throw new TrustFrameworkValidationException("At least one role is required");
        }
        if (roles.size() > maxItems) {
            throw new TrustFrameworkLimitExceededException("roles exceeds configured limit: " + maxItems);
        }
        if (repositoryPort.findParticipantByDirectoryId(normDirectoryId).isPresent()) {
            throw new TrustFrameworkConflictException("Participant already exists for directoryId: " + normDirectoryId);
        }
        Instant now = clock.instant();
        String participantId = "tfp-" + UUID.randomUUID().toString().substring(0, 8);
        TrustFrameworkParticipant participant = new TrustFrameworkParticipant(
                participantId,
                organisationName,
                jurisdiction,
                normDirectoryId,
                roles,
                TrustFrameworkStatus.ACTIVE,
                jwksUri,
                now,
                now
        );
        return repositoryPort.saveParticipant(participant);
    }

    @Override
    public List<TrustFrameworkParticipant> listDirectoryParticipants() {
        requireEnabled();
        return repositoryPort.listParticipants(maxItems);
    }

    @Override
    public TrustFrameworkParticipant revokeParticipant(String participantId, String traceparent) {
        requireEnabled();
        String id = requireNonBlank(participantId, "participantId is required");
        TrustFrameworkParticipant current = repositoryPort.findParticipantById(id)
                .orElseThrow(() -> new TrustFrameworkNotFoundException("Trust Framework participant not found: " + id));
        Instant now = clock.instant();
        TrustFrameworkParticipant revoked = repositoryPort.saveParticipant(current.revoke(now));
        repositoryPort.saveOutboxEvent(new TrustFrameworkOutboxEvent(
                "tfevt-" + UUID.randomUUID().toString().substring(0, 8),
                "ce-" + UUID.randomUUID().toString().substring(0, 8),
                "ae.opf.trustframework.participant.revoked.v1",
                traceparent,
                revoked.participantId(),
                null,
                "{\"participantId\":\"" + revoked.participantId() + "\",\"status\":\"REVOKED\"}",
                now
        ));
        return revoked;
    }

    @Override
    public DynamicClientRegistration registerDynamicClient(
            String idempotencyKey,
            String softwareStatement,
            String clientName,
            Set<TrustFrameworkRole> requestedRoles,
            Set<String> requestedScopes,
            List<String> redirectUris,
            String traceparent
    ) {
        requireEnabled();
        String idemKey = requireNonBlank(idempotencyKey, "Idempotency-Key header is required");
        String rawSsa = requireNonBlank(softwareStatement, "softwareStatement is required");
        String normClientName = requireNonBlank(clientName, "clientName is required");
        if (requestedRoles == null || requestedRoles.isEmpty()) {
            throw new TrustFrameworkValidationException("At least one requestedRole is required");
        }
        if (redirectUris == null || redirectUris.isEmpty()) {
            throw new TrustFrameworkValidationException("At least one HTTPS redirectUri is required");
        }
        if (redirectUris.size() > maxItems || (requestedScopes != null && requestedScopes.size() > maxItems)
                || requestedRoles.size() > maxItems) {
            throw new TrustFrameworkLimitExceededException("DCR request exceeds configured maxItems limit: " + maxItems);
        }
        List<String> normalizedRedirects = new ArrayList<>(redirectUris.size());
        for (String uri : redirectUris) {
            normalizedRedirects.add(TrustFrameworkParticipant.requireHttpsUri(uri, "redirectUri"));
        }

        Instant now = clock.instant();
        SoftwareStatementAssertion ssa = ssaVerifierPort.verify(rawSsa, now);
        TrustFrameworkParticipant participant = repositoryPort.findParticipantById(ssa.participantId())
                .orElseThrow(() -> new TrustFrameworkNotFoundException(
                        "Trust Framework participant not found: " + ssa.participantId()));

        participant.assertActive();
        ssa.validateAgainstParticipant(participant, now);

        if (!ssa.declaredRoles().containsAll(requestedRoles) || !participant.roles().containsAll(requestedRoles)) {
            throw new TrustFrameworkRoleViolationException(
                    "Requested roles " + requestedRoles + " exceed SSA/directory roles " + ssa.declaredRoles());
        }
        Set<String> grantedScopes = TrustFrameworkRole.validateRequestedScopesForRoles(requestedScopes, requestedRoles);

        String fingerprint = DynamicClientRegistration.computeRequestFingerprint(
                rawSsa, normClientName, requestedRoles, grantedScopes, normalizedRedirects);

        Optional<DynamicClientRegistration> existing =
                repositoryPort.findClientByIdempotencyKey(participant.participantId(), idemKey);
        if (existing.isPresent()) {
            DynamicClientRegistration prev = existing.get();
            if (!prev.requestFingerprint().equals(fingerprint)) {
                throw new TrustFrameworkConflictException(
                        "Idempotency-Key conflict on DCR registration: " + idemKey);
            }
            return prev;
        }

        String clientId = "dcr-" + UUID.randomUUID().toString().substring(0, 8);
        DynamicClientRegistration saved = repositoryPort.saveClient(new DynamicClientRegistration(
                clientId,
                participant.participantId(),
                ssa.ssaId(),
                ssa.softwareId(),
                normClientName,
                idemKey,
                fingerprint,
                requestedRoles,
                grantedScopes,
                normalizedRedirects,
                ssa.jwkThumbprint(),
                TrustFrameworkStatus.ACTIVE,
                now,
                now
        ));

        repositoryPort.saveOutboxEvent(new TrustFrameworkOutboxEvent(
                "tfevt-" + UUID.randomUUID().toString().substring(0, 8),
                "ce-" + UUID.randomUUID().toString().substring(0, 8),
                "ae.opf.trustframework.dcr.registered.v1",
                traceparent,
                participant.participantId(),
                saved.clientId(),
                "{\"clientId\":\"" + saved.clientId() + "\",\"participantId\":\"" + participant.participantId()
                        + "\",\"roles\":" + requestedRoles.size() + "}",
                now
        ));

        return saved;
    }

    @Override
    public boolean verifyClientRoleAccess(String clientId, TrustFrameworkRole requiredRole, String requiredScope) {
        requireEnabled();
        String normClientId = requireNonBlank(clientId, "clientId is required");
        DynamicClientRegistration client = repositoryPort.findClientById(normClientId)
                .orElseThrow(() -> new TrustFrameworkNotFoundException("DCR client not found: " + normClientId));
        TrustFrameworkParticipant participant = repositoryPort.findParticipantById(client.participantId())
                .orElseThrow(() -> new TrustFrameworkNotFoundException(
                        "Trust Framework participant not found: " + client.participantId()));
        participant.assertActive();
        client.assertAuthorizedForRoleAndScope(requiredRole, requiredScope);
        return true;
    }

    @Override
    public List<TrustFrameworkOutboxEvent> listOutboxEvents() {
        requireEnabled();
        return repositoryPort.listOutboxEvents(maxItems);
    }

    private void requireEnabled() {
        if (!enabled) {
            throw new TrustFrameworkFeatureDisabledException(
                    "Trust Framework DCR feature is disabled via OPF_DCR_ENABLED kill switch");
        }
    }

    private static String requireNonBlank(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new TrustFrameworkValidationException(message);
        }
        return value.trim();
    }
}
