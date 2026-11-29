package com.xbank.opf.mediator.domain.port.out;

import com.xbank.opf.mediator.domain.model.PaymentCommand;

import java.util.Optional;

public interface PaymentCommandRepositoryPort {

    PaymentCommand save(PaymentCommand command);

    Optional<PaymentCommand> findById(String commandId);

    Optional<PaymentCommand> findByIdempotencyKey(String idempotencyKey);
}
