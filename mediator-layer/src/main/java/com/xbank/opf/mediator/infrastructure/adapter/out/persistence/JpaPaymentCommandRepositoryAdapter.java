package com.xbank.opf.mediator.infrastructure.adapter.out.persistence;

import com.xbank.opf.mediator.domain.model.PaymentCommand;
import com.xbank.opf.mediator.domain.port.out.PaymentCommandRepositoryPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
@ConditionalOnProperty(name = "opf.mediator.persistence.mode", havingValue = "jpa")
public class JpaPaymentCommandRepositoryAdapter implements PaymentCommandRepositoryPort {

    private final SpringDataPaymentCommandRepository repository;

    public JpaPaymentCommandRepositoryAdapter(SpringDataPaymentCommandRepository repository) {
        this.repository = repository;
    }

    @Override
    public PaymentCommand save(PaymentCommand command) {
        PaymentCommandJpaEntity entity = repository.findById(command.commandId())
                .map(existing -> {
                    existing.updateFromDomain(command);
                    return existing;
                })
                .orElseGet(() -> PaymentCommandJpaEntity.fromDomain(command));
        return repository.saveAndFlush(entity).toDomain();
    }

    @Override
    public Optional<PaymentCommand> findById(String commandId) {
        return repository.findById(commandId).map(PaymentCommandJpaEntity::toDomain);
    }

    @Override
    public Optional<PaymentCommand> findByIdempotencyKey(String idempotencyKey) {
        return repository.findByIdempotencyKey(idempotencyKey).map(PaymentCommandJpaEntity::toDomain);
    }
}
