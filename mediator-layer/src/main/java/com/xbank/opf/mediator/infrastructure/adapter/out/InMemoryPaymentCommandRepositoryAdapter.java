package com.xbank.opf.mediator.infrastructure.adapter.out;

import com.xbank.opf.mediator.domain.model.PaymentCommand;
import com.xbank.opf.mediator.domain.port.out.PaymentCommandRepositoryPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Repository
@ConditionalOnProperty(name = "opf.mediator.persistence.mode", havingValue = "memory", matchIfMissing = true)
public class InMemoryPaymentCommandRepositoryAdapter implements PaymentCommandRepositoryPort {

    private final ConcurrentMap<String, PaymentCommand> byId = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, String> idByIdempotencyKey = new ConcurrentHashMap<>();

    @Override
    public PaymentCommand save(PaymentCommand command) {
        byId.put(command.commandId(), command);
        idByIdempotencyKey.put(command.idempotencyKey(), command.commandId());
        return command;
    }

    @Override
    public Optional<PaymentCommand> findById(String commandId) {
        return Optional.ofNullable(byId.get(commandId));
    }

    @Override
    public Optional<PaymentCommand> findByIdempotencyKey(String idempotencyKey) {
        String commandId = idByIdempotencyKey.get(idempotencyKey);
        if (commandId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(byId.get(commandId));
    }
}
