package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.DynamicClientRegistration;
import com.xbank.opf.party.domain.model.TrustFrameworkOutboxEvent;
import com.xbank.opf.party.domain.model.TrustFrameworkParticipant;
import java.util.List;
import java.util.Optional;

public interface TrustFrameworkRepositoryPort {
    TrustFrameworkParticipant saveParticipant(TrustFrameworkParticipant participant);

    Optional<TrustFrameworkParticipant> findParticipantById(String participantId);

    Optional<TrustFrameworkParticipant> findParticipantByDirectoryId(String directoryId);

    List<TrustFrameworkParticipant> listParticipants(int limit);

    DynamicClientRegistration saveClient(DynamicClientRegistration client);

    Optional<DynamicClientRegistration> findClientById(String clientId);

    Optional<DynamicClientRegistration> findClientByIdempotencyKey(String participantId, String idempotencyKey);

    TrustFrameworkOutboxEvent saveOutboxEvent(TrustFrameworkOutboxEvent event);

    List<TrustFrameworkOutboxEvent> listOutboxEvents(int limit);
}
