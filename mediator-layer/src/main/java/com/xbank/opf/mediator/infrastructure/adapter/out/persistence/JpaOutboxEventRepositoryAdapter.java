package com.xbank.opf.mediator.infrastructure.adapter.out.persistence;

import com.xbank.opf.mediator.domain.model.OutboxEvent;
import com.xbank.opf.mediator.domain.model.OutboxEventStatus;
import com.xbank.opf.mediator.domain.port.out.OutboxEventRepositoryPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
@ConditionalOnProperty(name = "opf.mediator.persistence.mode", havingValue = "jpa")
public class JpaOutboxEventRepositoryAdapter implements OutboxEventRepositoryPort {

    private static final List<OutboxEventStatus> DISPATCHABLE_STATUSES =
            List.of(OutboxEventStatus.PENDING, OutboxEventStatus.FAILED);

    private final SpringDataOutboxEventRepository repository;

    public JpaOutboxEventRepositoryAdapter(SpringDataOutboxEventRepository repository) {
        this.repository = repository;
    }

    @Override
    public OutboxEvent save(OutboxEvent event) {
        return repository.saveAndFlush(OutboxEventJpaEntity.fromDomain(event)).toDomain();
    }

    @Override
    public Optional<OutboxEvent> findById(String eventId) {
        return repository.findById(eventId).map(OutboxEventJpaEntity::toDomain);
    }

    @Override
    public List<OutboxEvent> findDispatchableEvents() {
        return repository.findByStatusInOrderByCreatedAtAscEventIdAsc(DISPATCHABLE_STATUSES).stream()
                .map(OutboxEventJpaEntity::toDomain)
                .filter(OutboxEvent::isDispatchable)
                .toList();
    }
}
