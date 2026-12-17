package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.DynamicClientRegistration;
import com.xbank.opf.party.domain.model.TrustFrameworkOutboxEvent;
import com.xbank.opf.party.domain.model.TrustFrameworkParticipant;
import com.xbank.opf.party.domain.model.TrustFrameworkRole;
import java.util.List;
import java.util.Set;

public interface ManageTrustFrameworkDcrUseCase {
    TrustFrameworkParticipant registerParticipant(
            String organisationName,
            String jurisdiction,
            String directoryId,
            Set<TrustFrameworkRole> roles,
            String jwksUri
    );

    List<TrustFrameworkParticipant> listDirectoryParticipants();

    TrustFrameworkParticipant revokeParticipant(String participantId, String traceparent);

    DynamicClientRegistration registerDynamicClient(
            String idempotencyKey,
            String softwareStatement,
            String clientName,
            Set<TrustFrameworkRole> requestedRoles,
            Set<String> requestedScopes,
            List<String> redirectUris,
            String traceparent
    );

    boolean verifyClientRoleAccess(String clientId, TrustFrameworkRole requiredRole, String requiredScope);

    List<TrustFrameworkOutboxEvent> listOutboxEvents();
}
