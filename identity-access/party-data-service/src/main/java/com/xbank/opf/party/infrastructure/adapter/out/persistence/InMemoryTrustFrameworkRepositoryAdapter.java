package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.DynamicClientRegistration;
import com.xbank.opf.party.domain.model.TrustFrameworkOutboxEvent;
import com.xbank.opf.party.domain.model.TrustFrameworkParticipant;
import com.xbank.opf.party.domain.port.out.TrustFrameworkRepositoryPort;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Repository;

/**
 * OPF-27 (OF-04): Bounded thread-safe repository adapter for Trust Framework participants,
 * dynamic client registrations, and CloudEvents outbox records.
 */
@Repository
public class InMemoryTrustFrameworkRepositoryAdapter implements TrustFrameworkRepositoryPort {

    private final Map<String, TrustFrameworkParticipant> participants = new ConcurrentHashMap<>();
    private final Map<String, String> directoryIndex = new ConcurrentHashMap<>();
    private final Map<String, DynamicClientRegistration> clients = new ConcurrentHashMap<>();
    private final Map<String, String> clientIdempotencyIndex = new ConcurrentHashMap<>();
    private final Map<String, TrustFrameworkOutboxEvent> outboxEvents = new ConcurrentHashMap<>();

    @Override
    public TrustFrameworkParticipant saveParticipant(TrustFrameworkParticipant participant) {
        participants.put(participant.participantId(), participant);
        directoryIndex.put(participant.directoryId(), participant.participantId());
        return participant;
    }

    @Override
    public Optional<TrustFrameworkParticipant> findParticipantById(String participantId) {
        return Optional.ofNullable(participants.get(participantId));
    }

    @Override
    public Optional<TrustFrameworkParticipant> findParticipantByDirectoryId(String directoryId) {
        String id = directoryIndex.get(directoryId);
        return id == null ? Optional.empty() : Optional.ofNullable(participants.get(id));
    }

    @Override
    public List<TrustFrameworkParticipant> listParticipants(int limit) {
        int cap = Math.max(1, limit);
        return participants.values().stream()
                .sorted(Comparator.comparing(TrustFrameworkParticipant::registeredAt))
                .limit(cap)
                .toList();
    }

    @Override
    public DynamicClientRegistration saveClient(DynamicClientRegistration client) {
        clients.put(client.clientId(), client);
        clientIdempotencyIndex.put(client.participantId() + "|" + client.idempotencyKey(), client.clientId());
        return client;
    }

    @Override
    public Optional<DynamicClientRegistration> findClientById(String clientId) {
        return Optional.ofNullable(clients.get(clientId));
    }

    @Override
    public Optional<DynamicClientRegistration> findClientByIdempotencyKey(String participantId, String idempotencyKey) {
        String id = clientIdempotencyIndex.get(participantId + "|" + idempotencyKey);
        return id == null ? Optional.empty() : Optional.ofNullable(clients.get(id));
    }

    @Override
    public TrustFrameworkOutboxEvent saveOutboxEvent(TrustFrameworkOutboxEvent event) {
        outboxEvents.put(event.eventId(), event);
        return event;
    }

    @Override
    public List<TrustFrameworkOutboxEvent> listOutboxEvents(int limit) {
        int cap = Math.max(1, limit);
        return outboxEvents.values().stream()
                .sorted(Comparator.comparing(TrustFrameworkOutboxEvent::occurredAt))
                .limit(cap)
                .toList();
    }

    public List<DynamicClientRegistration> snapshotClients(int limit) {
        return clients.values().stream()
                .sorted(Comparator.comparing(DynamicClientRegistration::createdAt))
                .limit(Math.max(1, limit))
                .toList();
    }
}
